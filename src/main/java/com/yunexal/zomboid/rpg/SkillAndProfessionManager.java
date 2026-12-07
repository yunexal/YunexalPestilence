package com.yunexal.zomboid.rpg;

import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public class SkillAndProfessionManager implements Listener, TabExecutor {

    public enum Profession {
        MAN_AT_ARMS(
                "MAN_AT_ARMS",
                "Королівський Латник",
                Material.IRON_CHESTPLATE,
                NamedTextColor.GOLD,
                new String[]{
                        "Ветеран важкої піхоти королівського гарнізону.",
                        "Звик носити лати та битися в перших рядах."
                },
                new String[]{
                        "+6.0 кг максимальної переносимої ваги",
                        "+15% шкоди всією холодною зброєю",
                        "Старт: Фехтування II рівня та Важка зброя II рівня"
                },
                "Посилений пайок солонини (x2)"
        ),
        PLAGUE_DOCTOR(
                "PLAGUE_DOCTOR",
                "Чумний Лікар Ордену",
                Material.GOLDEN_APPLE,
                NamedTextColor.AQUA,
                new String[]{
                        "Вчений-хірург Ордену Святого Лазаря,",
                        "що вивчав Мор у заражених кварталах столиці."
                },
                new String[]{
                        "+40% ефективності перев'язки та хірургії",
                        "Точна діагностика фази Чуми та інфекцій",
                        "Старт: Медицина III рівня + Хірургічна голка"
                },
                "Хірургічна голка з ниткою"
        ),
        RANGER(
                "RANGER",
                "Королівський Єгер-Слідопит",
                Material.BOW,
                NamedTextColor.GREEN,
                new String[]{
                        "Мисливець та розвідник прикордонних лісів,",
                        "майстер безшумного пересування та стрільби."
                },
                new String[]{
                        "-30% радіусу шуму під час руху",
                        "+25% шкоди з луків та арбалетів",
                        "Старт: Стрільба II рівня та Скритність II рівня"
                },
                "Лук Єгеря та сагайдак стріл (x16)"
        ),
        BLACKSMITH(
                "BLACKSMITH",
                "Майстер-Зброяр Гільдії",
                Material.ANVIL,
                NamedTextColor.RED,
                new String[]{
                        "Коваль зброярського цеху, здатний підтримувати",
                        "мечі та сокири гострими навіть у руїнах."
                },
                new String[]{
                        "+50% відновлення міцності точильним бруском",
                        "40% шанс не витратити брусок при заточці",
                        "Старт: Ковальство III рівня + Точильний брусок"
                },
                "Точильний брусок"
        ),
        APOTHECARY(
                "APOTHECARY",
                "Травник-Алхімік",
                Material.BREWING_STAND,
                NamedTextColor.LIGHT_PURPLE,
                new String[]{
                        "Знавець цілющих трав, настоянок та отрут,",
                        "що рятував містян від лихоманки й холери."
                },
                new String[]{
                        "Імунітет до легкого харчового отруєння",
                        "Подвійний шанс знайти трави й медикаменти",
                        "Старт: Медицина II рівня + Макова настоянка"
                },
                "Макова настоянка (Аналгетик)"
        ),
        CARPENTER(
                "CARPENTER",
                "Облоговий Тесляр",
                Material.IRON_AXE,
                NamedTextColor.YELLOW,
                new String[]{
                        "Інженер оборонних споруд та барикад,",
                        "незамінний при укріпленні сховків на ніч."
                },
                new String[]{
                        "Барикади міцніші, швидше зведення укріплень",
                        "Ефективний розбір барикад та дверей",
                        "Старт: Теслярство III рівня + Залізний лом"
                },
                "Залізний лом"
        );

        public final String id;
        public final String displayName;
        public final Material icon;
        public final NamedTextColor color;
        public final String[] loreDescription;
        public final String[] bonuses;
        public final String signatureItemName;

        Profession(String id, String displayName, Material icon, NamedTextColor color,
                   String[] loreDescription, String[] bonuses, String signatureItemName) {
            this.id = id;
            this.displayName = displayName;
            this.icon = icon;
            this.color = color;
            this.loreDescription = loreDescription;
            this.bonuses = bonuses;
            this.signatureItemName = signatureItemName;
        }

        @Nullable
        public static Profession fromId(@Nullable String id) {
            if (id == null || id.isEmpty() || "VAGRANT".equalsIgnoreCase(id)) {
                return null;
            }
            for (Profession p : values()) {
                if (p.id.equalsIgnoreCase(id)) {
                    return p;
                }
            }
            return null;
        }
    }

    public record SkillDefinition(
            int index,
            String name,
            Material icon,
            NamedTextColor color,
            String subtitle,
            String perLevelDescription
    ) {}

    public static final SkillDefinition[] SKILLS = new SkillDefinition[]{
            new SkillDefinition(
                    PlayerSurvivalState.SKILL_BLADES,
                    "Фехтування клинками",
                    Material.IRON_SWORD,
                    NamedTextColor.RED,
                    "Мечі, шаблі та кинджали",
                    "+4% шкоди клинками та +3% шанс кровотечі за рівень"
            ),
            new SkillDefinition(
                    PlayerSurvivalState.SKILL_BLUNT,
                    "Важка та дробляча зброя",
                    Material.IRON_AXE,
                    NamedTextColor.GOLD,
                    "Сокири, булави, молоти та ломи",
                    "+5% шкоди та +3% шанс оглушити ціль за рівень"
            ),
            new SkillDefinition(
                    PlayerSurvivalState.SKILL_ARCHERY,
                    "Стрільба",
                    Material.CROSSBOW,
                    NamedTextColor.GREEN,
                    "Луки та арбалети",
                    "+5% шкоди стрілами й болтами за рівень"
            ),
            new SkillDefinition(
                    PlayerSurvivalState.SKILL_ATHLETICS,
                    "Атлетика та Витривалість",
                    Material.LEATHER_BOOTS,
                    NamedTextColor.AQUA,
                    "Біг, маневри та перенесення вантажів",
                    "+1.5 кг макс. ваги та -4% витрати стаміни за рівень"
            ),
            new SkillDefinition(
                    PlayerSurvivalState.SKILL_STEALTH,
                    "Скритність",
                    Material.DARK_OAK_DOOR,
                    NamedTextColor.DARK_AQUA,
                    "Тихе підкрадання та удари зі спини",
                    "-4% радіусу шуму та +6% критичної шкоди зі спини за рівень"
            ),
            new SkillDefinition(
                    PlayerSurvivalState.SKILL_MEDICINE,
                    "Польова Медицина та Хірургія",
                    Material.PAPER,
                    NamedTextColor.LIGHT_PURPLE,
                    "Перев'язки, накладання швів та антисептика",
                    "+6% швидкості загоєння ран та -5% ризику сепсису за рівень"
            ),
            new SkillDefinition(
                    PlayerSurvivalState.SKILL_CARPENTRY,
                    "Теслярство та Фортифікація",
                    Material.OAK_PLANKS,
                    NamedTextColor.YELLOW,
                    "Барикади, загострені кілки та обробка дерева",
                    "+5% міцності барикад та якості дерев'яних виробів за рівень"
            ),
            new SkillDefinition(
                    PlayerSurvivalState.SKILL_SMITHING,
                    "Ковальство та Зброярство",
                    Material.FLINT,
                    NamedTextColor.GRAY,
                    "Заточка клинків, переплавка брухту та ремонт",
                    "+6% ефективності ремонту й заточки зброї за рівень"
            )
    };

    private static final int[] PROFESSION_SLOTS = {10, 11, 12, 14, 15, 16};
    private static final int[] SKILL_SLOTS = {28, 29, 30, 31, 32, 33, 34, 40};

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final Map<UUID, Long> moveXpCooldown = new ConcurrentHashMap<>();
    private final Set<UUID> professionGearClaimed = ConcurrentHashMap.newKeySet();

    public SkillAndProfessionManager(Plugin plugin, ZomboidConfig cfg, StateManager stateManager) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.stateManager = stateManager;
    }

    public static double getRequiredXpForNextLevel(int currentLevel) {
        return Math.round(100.0 * currentLevel * 1.35);
    }

    public static String getProfessionTitle(String professionId) {
        Profession p = Profession.fromId(professionId);
        return p != null ? p.displayName : "Безрідний Скиталець";
    }

    public void recalculateMaxWeight(PlayerSurvivalState st) {
        double base = 26.0;
        if ("MAN_AT_ARMS".equalsIgnoreCase(st.professionId)) {
            base += 6.0;
        }
        int athleticsLvl = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_ATHLETICS]);
        base += (athleticsLvl - 1) * 1.5;
        st.maxWeightKg = base;
    }

    public void addSkillXp(Player player, int skillIndex, double amount) {
        if (player == null || amount <= 0 || skillIndex < 0 || skillIndex >= 8) {
            return;
        }
        PlayerSurvivalState st = stateManager.get(player);
        int currentLevel = st.skillLevels[skillIndex];
        if (currentLevel >= 10) {
            st.skillXp[skillIndex] = 0.0;
            return;
        }

        st.skillXp[skillIndex] += amount;
        double threshold = getRequiredXpForNextLevel(currentLevel);

        boolean leveledUp = false;
        while (st.skillLevels[skillIndex] < 10 && st.skillXp[skillIndex] >= threshold) {
            st.skillXp[skillIndex] -= threshold;
            st.skillLevels[skillIndex]++;
            leveledUp = true;
            threshold = getRequiredXpForNextLevel(st.skillLevels[skillIndex]);
        }

        if (st.skillLevels[skillIndex] >= 10) {
            st.skillXp[skillIndex] = 0.0;
        }

        if (skillIndex == PlayerSurvivalState.SKILL_ATHLETICS) {
            recalculateMaxWeight(st);
        }

        if (leveledUp) {
            int newLvl = st.skillLevels[skillIndex];
            SkillDefinition def = SKILLS[skillIndex];
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.85f, 1.15f);
            player.sendMessage(Component.text("✦ [Розвиток Навички] ", NamedTextColor.GOLD)
                    .append(Component.text(def.name(), def.color()))
                    .append(Component.text(" підвищено до рівня ", NamedTextColor.GRAY))
                    .append(Component.text(newLvl + "/10", NamedTextColor.GREEN))
                    .append(Component.text("! (" + def.perLevelDescription() + ")", NamedTextColor.DARK_GRAY)));

            st.pushToast(Component.text("⬆ Навичка «" + def.name() + "» досягла " + newLvl + " рівня!", NamedTextColor.GOLD), 4500L);
        }
    }

    public void selectProfession(Player player, Profession profession) {
        PlayerSurvivalState st = stateManager.get(player);
        boolean inSpawnWorld = player.getWorld().getName().equalsIgnoreCase(cfg.spawnWorldName);
        boolean isVagrant = st.professionId == null || st.professionId.equalsIgnoreCase("VAGRANT");

        if (!isVagrant && !inSpawnWorld) {
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            player.sendMessage(Component.text("[Професії] Ви вже обрали свій шлях ("
                    + getProfessionTitle(st.professionId)
                    + "). Змінити професію можна лише у безпечному таборі спавну або після смерті.", NamedTextColor.RED));
            return;
        }

        st.professionId = profession.id;

        // Apply starting skill levels (ensuring we don't downgrade already earned higher levels, or reset base on fresh character)
        switch (profession) {
            case MAN_AT_ARMS -> {
                st.skillLevels[PlayerSurvivalState.SKILL_BLADES] = Math.max(st.skillLevels[PlayerSurvivalState.SKILL_BLADES], 2);
                st.skillLevels[PlayerSurvivalState.SKILL_BLUNT] = Math.max(st.skillLevels[PlayerSurvivalState.SKILL_BLUNT], 2);
            }
            case PLAGUE_DOCTOR -> {
                st.skillLevels[PlayerSurvivalState.SKILL_MEDICINE] = Math.max(st.skillLevels[PlayerSurvivalState.SKILL_MEDICINE], 3);
            }
            case RANGER -> {
                st.skillLevels[PlayerSurvivalState.SKILL_ARCHERY] = Math.max(st.skillLevels[PlayerSurvivalState.SKILL_ARCHERY], 2);
                st.skillLevels[PlayerSurvivalState.SKILL_STEALTH] = Math.max(st.skillLevels[PlayerSurvivalState.SKILL_STEALTH], 2);
            }
            case BLACKSMITH -> {
                st.skillLevels[PlayerSurvivalState.SKILL_SMITHING] = Math.max(st.skillLevels[PlayerSurvivalState.SKILL_SMITHING], 3);
            }
            case APOTHECARY -> {
                st.skillLevels[PlayerSurvivalState.SKILL_MEDICINE] = Math.max(st.skillLevels[PlayerSurvivalState.SKILL_MEDICINE], 2);
            }
            case CARPENTER -> {
                st.skillLevels[PlayerSurvivalState.SKILL_CARPENTRY] = Math.max(st.skillLevels[PlayerSurvivalState.SKILL_CARPENTRY], 3);
            }
        }

        recalculateMaxWeight(st);

        // Give signature item once per life / first selection
        if (isVagrant || !professionGearClaimed.contains(player.getUniqueId())) {
            professionGearClaimed.add(player.getUniqueId());
            grantSignatureItems(player, profession);
        }

        player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_IRON, 1.0f, 0.95f);
        player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.7f, 1.2f);
        player.sendMessage(Component.text("⚔ [Королівський Реєстр] Ви обрали професію: ", NamedTextColor.GOLD)
                .append(Component.text(profession.displayName, profession.color)));
        st.pushToast(Component.text("⚔ Обрано ремесло: " + profession.displayName, profession.color), 4000L);
    }

    private void grantSignatureItems(Player player, Profession profession) {
        List<ItemStack> items = new ArrayList<>();
        switch (profession) {
            case MAN_AT_ARMS -> {
                ItemStack meat = CustomItems.createSmokedMeat();
                meat.setAmount(2);
                items.add(meat);
            }
            case PLAGUE_DOCTOR -> items.add(CustomItems.createSurgicalNeedle());
            case RANGER -> {
                items.add(new ItemStack(Material.BOW, 1));
                items.add(new ItemStack(Material.ARROW, 16));
            }
            case BLACKSMITH -> items.add(CustomItems.createWhetstone());
            case APOTHECARY -> items.add(CustomItems.createPainkillerTincture());
            case CARPENTER -> items.add(CustomItems.createCrowbar());
        }
        for (ItemStack stack : items) {
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(stack);
            for (ItemStack drop : overflow.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), drop);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombatDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target)) {
            return;
        }

        Player attacker = null;
        boolean rangedAttack = false;

        if (event.getDamager() instanceof Player p) {
            attacker = p;
        } else if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) {
            attacker = p;
            rangedAttack = true;
        }

        if (attacker == null || attacker.equals(target)) {
            return;
        }

        PlayerSurvivalState st = stateManager.get(attacker);
        boolean isMonsterOrZombie = target instanceof Zombie || target instanceof Monster;

        if (rangedAttack) {
            int archeryLvl = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_ARCHERY]);
            double multiplier = 1.0 + (archeryLvl - 1) * 0.05;
            if ("RANGER".equalsIgnoreCase(st.professionId)) {
                multiplier += 0.25;
            }
            if (attacker.isSneaking() && isBehindTarget(attacker, target)) {
                int stealthLvl = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_STEALTH]);
                multiplier += stealthLvl * 0.06;
            }
            event.setDamage(event.getDamage() * multiplier);

            if (isMonsterOrZombie && event.getDamager() instanceof AbstractArrow) {
                addSkillXp(attacker, PlayerSurvivalState.SKILL_ARCHERY, 6.5);
            }
            return;
        }

        ItemStack weapon = attacker.getInventory().getItemInMainHand();
        Material type = weapon.getType();
        boolean isBlade = isBladeWeapon(type);
        boolean isBlunt = isBluntWeapon(type, weapon);

        double multiplier = 1.0;
        if ("MAN_AT_ARMS".equalsIgnoreCase(st.professionId) && (isBlade || isBlunt)) {
            multiplier += 0.15;
        }

        if (isBlade) {
            int bladeLvl = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_BLADES]);
            multiplier += (bladeLvl - 1) * 0.04;

            // Chance to inflict deep bleeding on target
            int bleedChance = 6 + bladeLvl * 3;
            if (ThreadLocalRandom.current().nextInt(100) < bleedChance) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 0, false, true, true));
                target.getWorld().spawnParticle(Particle.DAMAGE_INDICATOR, target.getLocation().add(0, 1.1, 0), 5, 0.25, 0.25, 0.25, 0.05);
            }
            if (isMonsterOrZombie) {
                addSkillXp(attacker, PlayerSurvivalState.SKILL_BLADES, 4.5);
            }
        } else if (isBlunt) {
            int bluntLvl = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_BLUNT]);
            multiplier += (bluntLvl - 1) * 0.05;

            // Chance to stun/stagger target
            int stunChance = 5 + bluntLvl * 3;
            if (ThreadLocalRandom.current().nextInt(100) < stunChance) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 3, false, true, true));
                target.getWorld().playSound(target.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.35f, 1.6f);
            }
            if (isMonsterOrZombie) {
                addSkillXp(attacker, PlayerSurvivalState.SKILL_BLUNT, 5.0);
            }
        }

        // Stealth backstab bonus
        if (attacker.isSneaking() && isBehindTarget(attacker, target)) {
            int stealthLvl = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_STEALTH]);
            multiplier += stealthLvl * 0.06;
            attacker.playSound(attacker.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 0.8f, 1.25f);
            if (isMonsterOrZombie) {
                addSkillXp(attacker, PlayerSurvivalState.SKILL_STEALTH, 5.5);
            }
        }

        event.setDamage(event.getDamage() * multiplier);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onZombieKill(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        Player killer = entity.getKiller();
        if (killer == null) {
            return;
        }
        if (entity instanceof Zombie || entity instanceof Monster) {
            PlayerSurvivalState st = stateManager.get(killer);
            st.zombiesKilled++;

            ItemStack weapon = killer.getInventory().getItemInMainHand();
            if (isBladeWeapon(weapon.getType())) {
                addSkillXp(killer, PlayerSurvivalState.SKILL_BLADES, 8.0);
            } else if (isBluntWeapon(weapon.getType(), weapon)) {
                addSkillXp(killer, PlayerSurvivalState.SKILL_BLUNT, 8.0);
            } else if (weapon.getType() == Material.BOW || weapon.getType() == Material.CROSSBOW) {
                addSkillXp(killer, PlayerSurvivalState.SKILL_ARCHERY, 9.0);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ())) {
            return;
        }

        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        Long last = moveXpCooldown.get(player.getUniqueId());
        if (last != null && now - last < 1200L) {
            return;
        }
        moveXpCooldown.put(player.getUniqueId(), now);

        if (player.isSprinting() && !player.isInsideVehicle() && !player.isFlying()) {
            addSkillXp(player, PlayerSurvivalState.SKILL_ATHLETICS, 1.1);
        } else if (player.isSneaking()) {
            boolean nearThreat = false;
            for (Entity nearby : player.getNearbyEntities(16.0, 8.0, 16.0)) {
                if (nearby instanceof Zombie || nearby instanceof Monster) {
                    nearThreat = true;
                    break;
                }
            }
            if (nearThreat) {
                addSkillXp(player, PlayerSurvivalState.SKILL_STEALTH, 2.2);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraftItem(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        ItemStack result = event.getRecipe().getResult();
        if (result == null || result.getType().isAir()) {
            return;
        }

        String customId = CustomItems.getItemId(result);
        if (customId != null) {
            switch (customId) {
                case "clean_bandage", "dirty_bandage", "splint", "herbal_poultice",
                     "herbal_tea", "painkiller_tincture", "purified_charcoal", "surgical_needle" ->
                        addSkillXp(player, PlayerSurvivalState.SKILL_MEDICINE, 12.0);
                case "wooden_stakes", "signal_torch" ->
                        addSkillXp(player, PlayerSurvivalState.SKILL_CARPENTRY, 14.0);
                case "whetstone", "crowbar", "lockpick", "iron_scrap" ->
                        addSkillXp(player, PlayerSurvivalState.SKILL_SMITHING, 15.0);
            }
            return;
        }

        String matName = result.getType().name();
        if (matName.contains("PLANKS") || matName.contains("FENCE") || matName.contains("DOOR")
                || matName.contains("TRAPDOOR") || matName.contains("CHEST") || matName.contains("BARREL")
                || matName.contains("STAIRS") || matName.contains("SLAB") || matName.equals("SHIELD")
                || matName.equals("CAMPFIRE")) {
            addSkillXp(player, PlayerSurvivalState.SKILL_CARPENTRY, 5.5);
        } else if (matName.contains("SWORD") || matName.contains("AXE") || matName.contains("PICKAXE")
                || matName.contains("SHOVEL") || matName.contains("HELMET") || matName.contains("CHESTPLATE")
                || matName.contains("LEGGINGS") || matName.contains("BOOTS") || matName.contains("IRON")
                || matName.contains("ANVIL") || matName.contains("CROSSBOW")) {
            addSkillXp(player, PlayerSurvivalState.SKILL_SMITHING, 8.0);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onManualLeftClick(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.LEFT_CLICK_AIR && action != Action.LEFT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = event.getItem();
        if (CustomItems.isCustomItem(item, "medical_manual")) {
            event.setCancelled(true);
            openSkillsGui(event.getPlayer());
        }
    }

    public void openSkillsGui(Player player) {
        PlayerSurvivalState st = stateManager.get(player);
        recalculateMaxWeight(st);

        SkillsGuiHolder holder = new SkillsGuiHolder();
        Inventory inv = Bukkit.createInventory(
                holder,
                54,
                Component.text("⚔ Ремесла та Навички Вижившого", NamedTextColor.DARK_GRAY)
        );
        holder.setInventory(inv);

        // Background filler
        ItemStack filler = createPane(Material.GRAY_STAINED_GLASS_PANE, " ");
        ItemStack border = createPane(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 54; i++) {
            inv.setItem(i, (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) ? border : filler);
        }

        // Slot 4: Survivor Dossier Header
        inv.setItem(4, buildSurvivorHeader(player, st));

        // Top section: 6 Medieval Professions
        Profession[] professions = Profession.values();
        boolean canSwitch = "VAGRANT".equalsIgnoreCase(st.professionId)
                || player.getWorld().getName().equalsIgnoreCase(cfg.spawnWorldName);

        for (int i = 0; i < professions.length; i++) {
            Profession prof = professions[i];
            boolean selected = prof.id.equalsIgnoreCase(st.professionId);
            inv.setItem(PROFESSION_SLOTS[i], buildProfessionItem(prof, selected, canSwitch));
        }

        // Center divider label (Slot 22)
        ItemStack skillsHeader = new ItemStack(Material.EXPERIENCE_BOTTLE);
        ItemMeta shMeta = skillsHeader.getItemMeta();
        shMeta.displayName(Component.text("✦ 8 Прогресивних Навичок Виживання (Рівні 1..10)", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        List<Component> shLore = new ArrayList<>();
        shLore.add(Component.text("Навички зростають автоматично під час бою,", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        shLore.add(Component.text("бігу, підкрадання, лікування та ремесла.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        shMeta.lore(shLore);
        skillsHeader.setItemMeta(shMeta);
        inv.setItem(22, skillsHeader);

        // Bottom section: 8 Skills
        for (int i = 0; i < SKILLS.length; i++) {
            inv.setItem(SKILL_SLOTS[i], buildSkillItem(SKILLS[i], st));
        }

        player.openInventory(inv);
        player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.0f);
    }

    private ItemStack buildSurvivorHeader(Player player, PlayerSurvivalState st) {
        ItemStack item = new ItemStack(Material.WRITABLE_BOOK);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("📜 Особова Справа: " + player.getName(), NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));

        int totalSkillLevels = 0;
        for (int lvl : st.skillLevels) {
            totalSkillLevels += lvl;
        }

        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Поточний фах: ", NamedTextColor.GRAY)
                .append(Component.text(getProfessionTitle(st.professionId), NamedTextColor.YELLOW))
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("Сумарний рівень навичок: ", NamedTextColor.GRAY)
                .append(Component.text(totalSkillLevels + " / 80", NamedTextColor.AQUA))
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("Макс. переносима вага: ", NamedTextColor.GRAY)
                .append(Component.text(String.format(Locale.US, "%.1f / %.1f кг", st.carryWeightKg, st.maxWeightKg), NamedTextColor.GREEN))
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.empty());
        lore.add(Component.text("▪ Днів прожито: ", NamedTextColor.GRAY)
                .append(Component.text(String.valueOf(st.daysSurvived), NamedTextColor.WHITE))
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("▪ Упокоєно заражених: ", NamedTextColor.GRAY)
                .append(Component.text(String.valueOf(st.zombiesKilled), NamedTextColor.RED))
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("▪ Обшукано будівель: ", NamedTextColor.GRAY)
                .append(Component.text(String.valueOf(st.buildingsSearched), NamedTextColor.GOLD))
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("▪ Прочитано хронік: ", NamedTextColor.GRAY)
                .append(Component.text(String.valueOf(st.loreScrollsRead), NamedTextColor.LIGHT_PURPLE))
                .decoration(TextDecoration.ITALIC, false));

        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildProfessionItem(Profession prof, boolean selected, boolean canSwitch) {
        ItemStack item = new ItemStack(prof.icon);
        ItemMeta meta = item.getItemMeta();
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);

        String prefix = selected ? "✔ [ОБРАНО] " : "⚔ ";
        meta.displayName(Component.text(prefix + prof.displayName, selected ? NamedTextColor.GREEN : prof.color)
                .decoration(TextDecoration.ITALIC, false));

        List<Component> lore = new ArrayList<>();
        for (String line : prof.loreDescription) {
            lore.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        }
        lore.add(Component.empty());
        lore.add(Component.text("Переваги ремесла:", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        for (String bonus : prof.bonuses) {
            lore.add(Component.text(" • " + bonus, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
        }
        lore.add(Component.text(" • Стартове спорядження: " + prof.signatureItemName, NamedTextColor.AQUA)
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.empty());

        if (selected) {
            lore.add(Component.text("✔ Це ваша поточна професія", NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false));
        } else if (canSwitch) {
            lore.add(Component.text("▶ Натисніть ЛКМ, щоб обрати цю професію!", NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false));
        } else {
            lore.add(Component.text("✖ Доступно для вибору на спавні або новому персонажу", NamedTextColor.RED).decoration(TextDecoration.ITALIC, false));
        }

        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildSkillItem(SkillDefinition def, PlayerSurvivalState st) {
        int lvl = Math.max(1, Math.min(10, st.skillLevels[def.index()]));
        double xp = st.skillXp[def.index()];
        double req = getRequiredXpForNextLevel(lvl);

        ItemStack item = new ItemStack(def.icon(), lvl);
        ItemMeta meta = item.getItemMeta();
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);

        meta.displayName(Component.text(def.name() + " [Рівень " + lvl + "/10]", def.color())
                .decoration(TextDecoration.ITALIC, false));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.text(def.subtitle(), NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.empty());

        if (lvl >= 10) {
            lore.add(Component.text("Прогрес: [██████████] МАКСИМУМ", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        } else {
            int filled = (int) Math.max(0, Math.min(10, Math.round((xp / req) * 10.0)));
            String bar = "█".repeat(filled) + "░".repeat(10 - filled);
            int pct = (int) Math.min(100, Math.round((xp / req) * 100.0));
            lore.add(Component.text("Прогрес: [", NamedTextColor.GRAY)
                    .append(Component.text(bar, def.color()))
                    .append(Component.text("] " + pct + "%", NamedTextColor.WHITE))
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text(String.format(Locale.US, "Досвід: %.0f / %.0f XP", xp, req), NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
        }

        lore.add(Component.empty());
        lore.add(Component.text("Ефект за рівень:", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text(" • " + def.perLevelDescription(), NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("Поточний бонус: " + formatCurrentSkillBonus(def.index(), lvl), NamedTextColor.GREEN)
                .decoration(TextDecoration.ITALIC, false));

        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private String formatCurrentSkillBonus(int index, int lvl) {
        return switch (index) {
            case PlayerSurvivalState.SKILL_BLADES -> "+" + ((lvl - 1) * 4) + "% шкоди, " + (6 + lvl * 3) + "% шанс кровотечі";
            case PlayerSurvivalState.SKILL_BLUNT -> "+" + ((lvl - 1) * 5) + "% шкоди, " + (5 + lvl * 3) + "% шанс оглушення";
            case PlayerSurvivalState.SKILL_ARCHERY -> "+" + ((lvl - 1) * 5) + "% шкоди стрілами й болтами";
            case PlayerSurvivalState.SKILL_ATHLETICS -> String.format(Locale.US, "+%.1f кг ваги, -%d%% витрати стаміни", (lvl - 1) * 1.5, (lvl - 1) * 4);
            case PlayerSurvivalState.SKILL_STEALTH -> "-" + ((lvl - 1) * 4) + "% шуму, +" + (lvl * 6) + "% крит зі спини";
            case PlayerSurvivalState.SKILL_MEDICINE -> "+" + ((lvl - 1) * 6) + "% загоєння, -" + ((lvl - 1) * 5) + "% ризику інфекції";
            case PlayerSurvivalState.SKILL_CARPENTRY -> "+" + ((lvl - 1) * 5) + "% міцності барикад та фортифікацій";
            case PlayerSurvivalState.SKILL_SMITHING -> "+" + ((lvl - 1) * 6) + "% відновлення міцності зброї";
            default -> "Активно";
        };
    }

    private ItemStack createPane(Material mat, String name) {
        ItemStack pane = new ItemStack(mat);
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(Component.text(name).decoration(TextDecoration.ITALIC, false));
        pane.setItemMeta(meta);
        return pane;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof SkillsGuiHolder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        int rawSlot = event.getRawSlot();
        Profession[] professions = Profession.values();
        for (int i = 0; i < PROFESSION_SLOTS.length; i++) {
            if (rawSlot == PROFESSION_SLOTS[i]) {
                selectProfession(player, professions[i]);
                openSkillsGui(player);
                return;
            }
        }
    }

    private boolean isBladeWeapon(Material mat) {
        if (mat == null) return false;
        String name = mat.name();
        return name.endsWith("_SWORD") || mat == Material.SHEARS;
    }

    private boolean isBluntWeapon(Material mat, ItemStack stack) {
        if (mat == null) return false;
        if (CustomItems.isCustomItem(stack, "crowbar")) {
            return true;
        }
        String name = mat.name();
        return name.endsWith("_AXE") || name.endsWith("_SHOVEL") || name.endsWith("_PICKAXE")
                || name.endsWith("_HOE") || mat == Material.MACE || mat == Material.STICK;
    }

    private boolean isBehindTarget(Player attacker, LivingEntity target) {
        Vector attackerDir = attacker.getLocation().getDirection().setY(0);
        Vector targetDir = target.getLocation().getDirection().setY(0);
        if (attackerDir.lengthSquared() < 1e-4 || targetDir.lengthSquared() < 1e-4) {
            return false;
        }
        attackerDir.normalize();
        targetDir.normalize();
        return attackerDir.dot(targetDir) > 0.45;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Ця команда доступна лише гравцям.", NamedTextColor.RED));
            return true;
        }

        if (args.length >= 1) {
            Profession chosen = Profession.fromId(args[0]);
            if (chosen == null && args.length >= 2 && "select".equalsIgnoreCase(args[0])) {
                chosen = Profession.fromId(args[1]);
            }
            if (chosen != null) {
                selectProfession(player, chosen);
                return true;
            }
        }

        openSkillsGui(player);
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toUpperCase(Locale.ROOT);
            List<String> matches = new ArrayList<>();
            for (Profession p : Profession.values()) {
                if (p.id.startsWith(prefix)) {
                    matches.add(p.id.toLowerCase(Locale.ROOT));
                }
            }
            return matches;
        }
        return Collections.emptyList();
    }

    private static final class SkillsGuiHolder implements InventoryHolder {
        private Inventory inventory;

        public void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }
}
