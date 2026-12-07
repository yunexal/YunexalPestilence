package com.yunexal.zomboid.survival;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.blocks.BarricadeManager;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public class TacticalAndWorldDetailManager extends BukkitRunnable implements Listener {

    private static final long SHOVE_COOLDOWN_MS = 1400L;
    private static final long FURNITURE_COOLDOWN_MS = 600_000L; // 10 minutes

    private static final Set<Material> SEARCHABLE_FURNITURE = Set.of(
            Material.BOOKSHELF,
            Material.CHISELED_BOOKSHELF,
            Material.LECTERN,
            Material.HAY_BLOCK,
            Material.CAULDRON,
            Material.WATER_CAULDRON,
            Material.FURNACE,
            Material.BLAST_FURNACE,
            Material.SMOKER,
            Material.COMPOSTER,
            Material.LOOM,
            Material.CARTOGRAPHY_TABLE,
            Material.SMITHING_TABLE,
            Material.NOTE_BLOCK,
            Material.JUKEBOX
    );

    private static final Set<Material> SCHOLARLY_FURNITURE = Set.of(
            Material.BOOKSHELF,
            Material.CHISELED_BOOKSHELF,
            Material.LECTERN,
            Material.CARTOGRAPHY_TABLE
    );

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final NoiseBus noiseBus;
    private final BarricadeManager barricadeManager;

    private final Map<UUID, Long> shoveCooldowns = new ConcurrentHashMap<>();
    private final Map<String, Long> searchedFurniture = new ConcurrentHashMap<>();

    public TacticalAndWorldDetailManager(Plugin plugin,
                                         ZomboidConfig cfg,
                                         StateManager stateManager,
                                         NoiseBus noiseBus,
                                         BarricadeManager barricadeManager) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.noiseBus = noiseBus;
        this.barricadeManager = barricadeManager;
    }

    // =========================================================================
    // 1. TACTICAL SHOVE / PUSH (Pressing 'F' when enemies are within 3.0 blocks)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTacticalShove(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!player.getWorld().getName().equals(cfg.worldName)) {
            return;
        }

        Location pLoc = player.getLocation();
        Vector lookDir = pLoc.getDirection().setY(0);
        if (lookDir.lengthSquared() < 0.0001) {
            return;
        }
        lookDir.normalize();

        List<Monster> frontalTargets = new ArrayList<>();
        for (Entity entity : player.getWorld().getNearbyEntities(pLoc, 3.2, 2.5, 3.2)) {
            if (!(entity instanceof Monster monster) || monster.isDead()) {
                continue;
            }
            double dist = monster.getLocation().distance(pLoc);
            if (dist > 3.0) {
                continue;
            }
            Vector toMob = monster.getLocation().toVector().subtract(pLoc.toVector()).setY(0);
            if (toMob.lengthSquared() < 0.0001 || toMob.normalize().dot(lookDir) >= 0.20) {
                frontalTargets.add(monster);
            }
        }

        if (frontalTargets.isEmpty()) {
            return; // Normal F-key hand swap when no enemy is in front
        }

        event.setCancelled(true);

        long now = System.currentTimeMillis();
        long cooldownUntil = shoveCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < cooldownUntil) {
            return;
        }

        PlayerSurvivalState st = stateManager.get(player);
        if (st.stamina < 10.0) {
            st.pushToast(Component.text("Надто виснажені для поштовху! (Потрібно 10 витривалості)", NamedTextColor.RED), 1800L);
            player.playSound(pLoc, Sound.ENTITY_PLAYER_BREATH, 0.7f, 0.75f);
            return;
        }

        st.stamina = Math.max(0.0, st.stamina - 10.0);
        shoveCooldowns.put(player.getUniqueId(), now + SHOVE_COOLDOWN_MS);
        player.swingMainHand();

        for (Monster target : frontalTargets) {
            Vector away = target.getLocation().toVector().subtract(pLoc.toVector()).setY(0);
            if (away.lengthSquared() < 0.0001) {
                away = lookDir.clone();
            } else {
                away.normalize();
            }
            Vector knockback = away.multiply(0.92).setY(0.28);
            target.setVelocity(knockback);
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 3, false, true, true));
            target.playHurtAnimation(0.0f);
            target.getWorld().spawnParticle(
                    Particle.CLOUD,
                    target.getLocation().add(0.0, 1.0, 0.0),
                    8, 0.25, 0.25, 0.25, 0.03
            );
        }

        player.getWorld().playSound(pLoc, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.1f, 0.85f);
        player.getWorld().playSound(pLoc, Sound.ITEM_SHIELD_BLOCK, 0.85f, 0.9f);
        noiseBus.emitNoise(player, pLoc, 7.5);
        st.skillXp[PlayerSurvivalState.SKILL_ATHLETICS] += 6.0;
        st.pushToast(Component.text("Поштовх! Мерця збито з рівноваги!", NamedTextColor.GOLD), 1900L);
    }

    // =========================================================================
    // 2. STEALTH BACKSTAB & STAGGERED EXECUTION
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTacticalMeleeDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) {
            return;
        }
        if (!(event.getEntity() instanceof Monster victim)) {
            return;
        }
        if (!player.getWorld().getName().equals(cfg.worldName)) {
            return;
        }

        PlayerSurvivalState st = stateManager.get(player);
        boolean backstabbed = false;

        // Stealth Backstab check on Zombie
        if (player.isSneaking() && victim instanceof Zombie zombie) {
            boolean unaware = zombie.getTarget() == null || !zombie.getTarget().equals(player);
            if (unaware) {
                Vector playerLook = player.getLocation().getDirection().setY(0);
                Vector zombieLook = zombie.getLocation().getDirection().setY(0);
                if (playerLook.lengthSquared() > 0.0001 && zombieLook.lengthSquared() > 0.0001) {
                    double dot = playerLook.normalize().dot(zombieLook.normalize());
                    if (dot > 0.35) {
                        int stealthLvl = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_STEALTH]);
                        double mult = 2.6 + stealthLvl * 0.12;
                        event.setDamage(event.getDamage() * mult);
                        backstabbed = true;

                        Location hitLoc = zombie.getLocation().add(0.0, 1.15, 0.0);
                        zombie.getWorld().playSound(hitLoc, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.2f, 0.75f);
                        zombie.getWorld().spawnParticle(
                                Particle.DUST,
                                hitLoc,
                                20, 0.28, 0.32, 0.28,
                                new Particle.DustOptions(Color.fromRGB(165, 12, 18), 1.5f)
                        );
                        st.skillXp[PlayerSurvivalState.SKILL_STEALTH] += 18.0;
                        st.pushToast(Component.text("Тихий удар у спину! (Крит)", NamedTextColor.DARK_RED), 2200L);
                    }
                }
            }
        }

        // Staggered Execution check (Slowness applied by Tactical Shove or traps)
        if (victim.hasPotionEffect(PotionEffectType.SLOWNESS)) {
            event.setDamage(event.getDamage() * 1.35);
            Location hitLoc = victim.getLocation().add(0.0, 1.0, 0.0);
            victim.getWorld().playSound(hitLoc, Sound.ENTITY_PLAYER_ATTACK_STRONG, 1.0f, 0.8f);
            victim.getWorld().spawnParticle(Particle.CRIT, hitLoc, 12, 0.25, 0.25, 0.25, 0.08);
            if (!backstabbed) {
                st.pushToast(Component.text("Добивання приголомшеного! (+35% шкоди)", NamedTextColor.GOLD), 1700L);
            }
        }
    }

    // =========================================================================
    // 3. FIELD WEAPON SHARPENING (Whetstone), LOCKPICKING & FURNITURE SEARCHING
    // =========================================================================

    @EventHandler(priority = EventPriority.LOW)
    public void onTacticalInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Player player = event.getPlayer();
        if (!player.getWorld().getName().equals(cfg.worldName)) {
            return;
        }

        ItemStack hand = event.getItem();
        Action action = event.getAction();
        PlayerSurvivalState st = stateManager.get(player);

        // 3A. Field Weapon Sharpening with Whetstone
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK)
                && CustomItems.isCustomItem(hand, "whetstone")) {
            event.setCancelled(true);
            handleWhetstoneSharpen(player, st, hand);
            return;
        }

        Block clicked = event.getClickedBlock();
        if (clicked == null || action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        // 3B. Lockpicking barricaded or locked doors while sneaking
        if (player.isSneaking() && CustomItems.isCustomItem(hand, "lockpick")) {
            if (handleLockpick(player, st, hand, clicked)) {
                event.setCancelled(true);
                return;
            }
        }

        // 4. Interactive Furniture & Ruin Searching (Shift + Right-Click with empty hand)
        if (player.isSneaking() && (hand == null || hand.getType().isAir())) {
            if (SEARCHABLE_FURNITURE.contains(clicked.getType())) {
                event.setCancelled(true);
                handleFurnitureSearch(player, st, clicked);
            }
        }
    }

    private void handleWhetstoneSharpen(Player player, PlayerSurvivalState st, ItemStack whetstone) {
        PlayerInventory inv = player.getInventory();
        ItemStack target = inv.getItemInOffHand();
        if (!isRepairableWeaponOrTool(target)) {
            target = null;
            for (int slot = 0; slot < 9; slot++) {
                ItemStack candidate = inv.getItem(slot);
                if (isRepairableWeaponOrTool(candidate)) {
                    target = candidate;
                    break;
                }
            }
        }

        if (target == null) {
            st.pushToast(Component.text("Візьміть пошкоджений меч або сокиру в ліву руку чи хотбар!", NamedTextColor.RED), 2400L);
            return;
        }

        ItemMeta meta = target.getItemMeta();
        if (!(meta instanceof Damageable damageable)) {
            return;
        }

        int maxDurability = target.getType().getMaxDurability();
        int smithLvl = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_SMITHING]);
        double restoreFraction = 0.35 + smithLvl * 0.05;
        int restoredPoints = Math.max(1, (int) Math.round(maxDurability * restoreFraction));
        int newDamage = Math.max(0, damageable.getDamage() - restoredPoints);
        damageable.setDamage(newDamage);
        target.setItemMeta(damageable);

        boolean savedByBlacksmith = "BLACKSMITH".equalsIgnoreCase(st.professionId)
                && ThreadLocalRandom.current().nextInt(100) < 25;
        if (!savedByBlacksmith) {
            whetstone.subtract(1);
        }

        st.skillXp[PlayerSurvivalState.SKILL_SMITHING] += 24.0;
        Location loc = player.getLocation();
        player.getWorld().playSound(loc, Sound.BLOCK_GRINDSTONE_USE, 0.9f, 1.15f);
        player.getWorld().spawnParticle(Particle.CRIT, loc.clone().add(0.0, 1.1, 0.0), 14, 0.25, 0.2, 0.25, 0.05);
        noiseBus.emitNoise(player, loc, 8.0);

        int pct = (int) Math.round(restoreFraction * 100.0);
        String suffix = savedByBlacksmith ? " (Коваль зберіг брусок!)" : "";
        st.pushToast(Component.text("Зброю нагострено (+" + pct + "% міцності)!" + suffix, NamedTextColor.GREEN), 2500L);
    }

    private boolean isRepairableWeaponOrTool(ItemStack item) {
        if (item == null || item.getType().isAir() || item.getType().getMaxDurability() <= 0) {
            return false;
        }
        String name = item.getType().name();
        boolean isWeaponOrTool = name.endsWith("_SWORD")
                || name.endsWith("_AXE")
                || name.endsWith("_PICKAXE")
                || name.endsWith("_SHOVEL")
                || name.endsWith("_HOE")
                || name.equals("TRIDENT")
                || name.equals("MACE");
        if (!isWeaponOrTool) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        return meta instanceof Damageable dmg && dmg.hasDamage() && dmg.getDamage() > 0;
    }

    private boolean handleLockpick(Player player, PlayerSurvivalState st, ItemStack lockpick, Block clicked) {
        Block base = BarricadeManager.normalizeDoorBase(clicked);
        boolean barricaded = barricadeManager != null && barricadeManager.isBarricaded(base);
        boolean isDoorOrTrap = base.getBlockData() instanceof Openable;

        if (!barricaded && !isDoorOrTrap) {
            return false;
        }

        int stealthLvl = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_STEALTH]);
        double breakChance = Math.max(0.10, 0.50 - stealthLvl * 0.04);
        boolean broke = ThreadLocalRandom.current().nextDouble() < breakChance;

        Location soundLoc = base.getLocation().add(0.5, 0.5, 0.5);
        noiseBus.emitNoise(player, soundLoc, 4.0);
        st.skillXp[PlayerSurvivalState.SKILL_STEALTH] += 16.0;

        if (broke) {
            lockpick.subtract(1);
            base.getWorld().playSound(soundLoc, Sound.ENTITY_ITEM_BREAK, 0.7f, 1.25f);
        } else {
            base.getWorld().playSound(soundLoc, Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.6f, 1.35f);
        }

        if (base.getBlockData() instanceof Openable openable) {
            openable.setOpen(!openable.isOpen());
            base.setBlockData(openable);
            String stateWord = openable.isOpen() ? "відімкнено" : "прикрито";
            String breakNote = broke ? " (Відмичка зламалась!)" : "";
            st.pushToast(Component.text("Замок тихо " + stateWord + "!" + breakNote,
                    broke ? NamedTextColor.YELLOW : NamedTextColor.GREEN), 2300L);
            return true;
        }

        // Barricaded window / glass block: quietly loosen it
        st.pushToast(Component.text(
                broke ? "Відмичка погнулась об кріплення барикади!" : "Кріплення барикади тихо послаблено.",
                NamedTextColor.YELLOW), 2200L);
        return true;
    }

    // =========================================================================
    // 4. INTERACTIVE FURNITURE & RUIN SEARCHING
    // =========================================================================

    private void handleFurnitureSearch(Player player, PlayerSurvivalState st, Block clicked) {
        String key = clicked.getWorld().getName() + ":" + clicked.getX() + ":" + clicked.getY() + ":" + clicked.getZ();
        long now = System.currentTimeMillis();
        long cooldownUntil = searchedFurniture.getOrDefault(key, 0L);

        Location centerLoc = clicked.getLocation().add(0.5, 0.5, 0.5);
        if (now < cooldownUntil) {
            clicked.getWorld().playSound(centerLoc, Sound.BLOCK_WOOD_HIT, 0.45f, 0.75f);
            st.pushToast(Component.text("Тут уже нещодавно нишпорили... Порожньо.", NamedTextColor.GRAY), 1900L);
            return;
        }

        searchedFurniture.put(key, now + FURNITURE_COOLDOWN_MS);
        st.buildingsSearched++;
        st.skillXp[PlayerSurvivalState.SKILL_STEALTH] += 8.0;

        clicked.getWorld().playSound(centerLoc, Sound.BLOCK_CHEST_OPEN, 0.45f, 1.3f);
        clicked.getWorld().playSound(centerLoc, Sound.ITEM_BOOK_PAGE_TURN, 0.85f, 0.95f);
        clicked.getWorld().spawnParticle(Particle.ASH, centerLoc.clone().add(0.0, 0.4, 0.0), 14, 0.25, 0.25, 0.25, 0.02);
        noiseBus.emitNoise(player, centerLoc, 6.0);

        boolean scholarly = SCHOLARLY_FURNITURE.contains(clicked.getType());
        int rolls = 1;
        if ("APOTHECARY".equalsIgnoreCase(st.professionId) || "RANGER".equalsIgnoreCase(st.professionId)) {
            if (ThreadLocalRandom.current().nextInt(100) < 55) {
                rolls++;
            }
        }

        List<ItemStack> found = new ArrayList<>();
        boolean foundLoreBook = false;
        for (int i = 0; i < rolls; i++) {
            ItemStack drop = rollFurnitureLoot(scholarly);
            if (drop != null) {
                if (drop.getType() == Material.WRITTEN_BOOK) {
                    foundLoreBook = true;
                }
                found.add(drop);
            }
        }

        if (found.isEmpty()) {
            st.pushToast(Component.text("Лише пил, попіл та павутиння...", NamedTextColor.GRAY), 2000L);
            return;
        }

        for (ItemStack item : found) {
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(item);
            for (ItemStack leftover : overflow.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), leftover);
            }
        }

        if (foundLoreBook) {
            st.loreScrollsRead++;
            player.playSound(centerLoc, Sound.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.9f, 1.0f);
            st.pushToast(Component.text("Знайдено стародавній літопис Валленгарду! (Сувоїв: " + st.loreScrollsRead + ")",
                    NamedTextColor.GOLD), 3000L);
        } else {
            st.pushToast(Component.text("Обшук завершено: знайдено корисні припаси (" + found.size() + " шт.)",
                    NamedTextColor.GREEN), 2200L);
        }
    }

    private ItemStack rollFurnitureLoot(boolean scholarly) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        if (scholarly && rng.nextInt(100) < 34) {
            return createKingdomLoreBook(rng.nextInt(5));
        }

        int roll = rng.nextInt(115);
        if (roll < 15) {
            return null; // 13% chance nothing
        } else if (roll < 26) {
            return CustomItems.createDirtyBandage();
        } else if (roll < 36) {
            return CustomItems.createCleanBandage();
        } else if (roll < 44) {
            return CustomItems.createHerbalPoultice();
        } else if (roll < 52) {
            return CustomItems.createSoapBar();
        } else if (roll < 60) {
            return CustomItems.createPurifiedCharcoal();
        } else if (roll < 68) {
            return CustomItems.createWhetstone();
        } else if (roll < 76) {
            return CustomItems.createLockpick();
        } else if (roll < 84) {
            return CustomItems.createIronScrap();
        } else if (roll < 92) {
            return CustomItems.createSmokedMeat();
        } else if (roll < 99) {
            return CustomItems.createSurgicalNeedle();
        } else if (roll < 105) {
            return CustomItems.createPainkillerTincture();
        } else if (roll < 109) {
            return CustomItems.createMedicalManual();
        } else {
            return createKingdomLoreBook(rng.nextInt(5));
        }
    }

    // =========================================================================
    // 5. LORE BOOKS OF THE UNIFIED KINGDOM (Vallengard Chronicles)
    // =========================================================================

    public ItemStack createKingdomLoreBook(int index) {
        int normalized = Math.floorMod(index, 5);
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setGeneration(BookMeta.Generation.ORIGINAL);

        switch (normalized) {
            case 0 -> {
                meta.setTitle("Хроніки Валленгарду, Том I: Падіння Столиці");
                meta.setAuthor("Архіваріус Ордену");
                meta.addPages(
                        Component.text("Рік 412 Єдиного Королівства.\n\nКоли дзвони Собору Валленгарду вдарили на сполох опівночі, ми думали, що це пожежа у млинах. Ніхто не знав, що сірий туман над річкою вже приніс Сіру Моровицю."),
                        Component.text("За три доби гарнізон внутрішньої цитаделі перестав відповідати на сигнали смолоскипів.\n\nТі, хто вчора стояв на варті біля Королівських Воріт, сьогодні бродять вулицями з порожніми очима й кидаються на кожен шурхіт.")
                );
            }
            case 1 -> {
                meta.setTitle("Щоденник Королівського Хірурга");
                meta.setAuthor("Мейстер Гален");
                meta.addPages(
                        Component.text("Спостереження лазарету №4.\n\nЗвичайна подряпина чи рвана рана ще дає шанс на порятунок, якщо негайно промити її березовим дьогтем або міцним дистилятом і перев'язати вивареним лляним бинтом."),
                        Component.text("Але глибокий укус — це вирок.\n\nЛихоманка починається за кілька хвилин. Спершу тремтять руки, потім мутніє зір, а в крові проростає чорна гнилизна. Хірургічна голка врятує плоть, та не душу.")
                );
            }
            case 2 -> {
                meta.setTitle("Указ про Карантин Провінцій");
                meta.setAuthor("Канцелярія Валленгарду");
                meta.addPages(
                        Component.text("ІМЕНЕМ КОРОНИ ВАЛЛЕНГАРДУ:\n\n1. Усі мости через Східне Графство Вестмарш та тракти до Північного Князівства Морн наказується забарикадувати дубовими дошками й рогатками."),
                        Component.text("2. Кожен вцілілий зобов'язаний змивати трупну кров лужним милом біля казанів та кип'ятити воду перед вживанням.\n\n3. Порушників тиші вночі карати вигнанням за Дикі Рубежі.")
                );
            }
            case 3 -> {
                meta.setTitle("Нотатки Коваля Гільдії");
                meta.setAuthor("Майстер Торвальд");
                meta.addPages(
                        Component.text("Західні Королівські Копальні замовкли, тож бережіть кожен уламок сталі.\n\nІржавий брухт можна переплавити в горні, а дрібнозернистий точильний брусок поверне гостроту навіть щербатому мечу просто в поході."),
                        Component.text("Порада молодим зброярам:\n\nКоли мерець підходить впритул — не махайте мечем наосліп. Збийте його з ніг різким поштовхом плеча, а вже приголомшеного добивайте напевно!")
                );
            }
            default -> {
                meta.setTitle("Таємниця Чумних Джерел");
                meta.setAuthor("Алхімік Северин");
                meta.addPages(
                        Component.text("Я дослідив криниці Південного Прикордоння Елден.\n\nВода в озерах і річках заражена трупною отрутою. Пити її сирою — вірна смерть від дизентерії чи чуми. Рятує лише крутий окріп і активоване березове вугілля."),
                        Component.text("Раз на п'ять ночей над Королівством сходить Кривавий Місяць.\n\nУ ці години мерці чують серцебиття крізь стіни. Забивайте вікна у чотири шари дощок і моліться до світанку.")
                );
            }
        }

        meta.lore(List.of(
                Component.text("Архівний літопис Єдиного Королівства", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("ПКМ — прочитати хроніку", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        ));
        book.setItemMeta(meta);
        return book;
    }

    // =========================================================================
    // 6. UNIFIED KINGDOM DISTRICT & PROVINCE TRACKER (Every 2s)
    // =========================================================================

    @Override
    public void run() {
        long now = System.currentTimeMillis();
        shoveCooldowns.entrySet().removeIf(e -> e.getValue() < now);
        searchedFurniture.entrySet().removeIf(e -> e.getValue() < now);

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.getWorld().getName().equals(cfg.worldName)) {
                continue;
            }

            PlayerSurvivalState st = stateManager.get(player);
            Location loc = player.getLocation();
            double x = loc.getX() - cfg.borderCenterX;
            double z = loc.getZ() - cfg.borderCenterZ;
            double dist = Math.hypot(x, z);

            String districtName;
            String districtSub;
            NamedTextColor districtColor;

            if (dist <= 75.0) {
                districtName = "Королівська Столиця Валленгард";
                districtSub = "Серце Єдиного Королівства";
                districtColor = NamedTextColor.GOLD;
            } else if (dist <= 165.0) {
                districtName = "Передмістя та Королівські Млини";
                districtSub = "Зовнішній пояс Столиці";
                districtColor = NamedTextColor.YELLOW;
            } else if (dist <= 1350.0) {
                if (z < -Math.abs(x)) {
                    districtName = "Північне Князівство Морн";
                    districtSub = "Холодні тракти та сторожові вежі";
                    districtColor = NamedTextColor.AQUA;
                } else if (z > Math.abs(x)) {
                    districtName = "Південне Прикордоння Елден";
                    districtSub = "Старі торгові шляхи та хутори";
                    districtColor = NamedTextColor.GREEN;
                } else if (x >= Math.abs(z)) {
                    districtName = "Східне Графство Вестмарш";
                    districtSub = "Ремісничі посади та переправи";
                    districtColor = NamedTextColor.GOLD;
                } else {
                    districtName = "Західні Королівські Копальні";
                    districtSub = "Рудні, лісопильні та застави";
                    districtColor = NamedTextColor.GRAY;
                }
            } else {
                districtName = "Дикі Рубежі Королівства";
                districtSub = "Закинуті землі за межею патрулів";
                districtColor = NamedTextColor.RED;
            }

            if (!districtName.equals(st.currentDistrict)) {
                st.currentDistrict = districtName;
                Title title = Title.title(
                        Component.text(districtName, districtColor),
                        Component.text(districtSub, NamedTextColor.GRAY),
                        Title.Times.times(Duration.ofMillis(500), Duration.ofMillis(2600), Duration.ofMillis(900))
                );
                player.showTitle(title);
                player.playSound(loc, Sound.BLOCK_BELL_RESONATE, 0.35f, 0.75f);
            }
        }
    }
}
