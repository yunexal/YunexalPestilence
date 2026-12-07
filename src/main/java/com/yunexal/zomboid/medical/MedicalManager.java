package com.yunexal.zomboid.medical;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Campfire;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Random;

public class MedicalManager extends BukkitRunnable implements Listener {

    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final NoiseBus noiseBus;
    private final Random random = new Random();

    public MedicalManager(ZomboidConfig cfg, StateManager stateManager, NoiseBus noiseBus) {
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.noiseBus = noiseBus;
    }

    public PlayerSurvivalState getState(Player player) {
        return stateManager.get(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVanillaRegain(EntityRegainHealthEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        if (event.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED
                || event.getRegainReason() == EntityRegainHealthEvent.RegainReason.REGEN) {
            event.setCancelled(true);
        }
    }

    @Override
    public void run() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead() || player.getGameMode() == org.bukkit.GameMode.CREATIVE
                    || player.getGameMode() == org.bukkit.GameMode.SPECTATOR
                    || player.getWorld().getName().equals(cfg.spawnWorldName)) {
                continue;
            }

            PlayerSurvivalState st = stateManager.get(player);

            // 1. World survival day counter
            long currentWorldDay = Math.floorDiv(player.getWorld().getFullTime(), 24000L);
            if (st.lastWorldDay == -1L) {
                st.lastWorldDay = currentWorldDay;
            } else if (currentWorldDay > st.lastWorldDay) {
                st.daysSurvived += (int) (currentWorldDay - st.lastWorldDay);
                st.lastWorldDay = currentWorldDay;
                st.pushToast(Component.text("Ви пережили ще один день (" + st.daysSurvived + ")", NamedTextColor.GOLD), 3000L);
            }

            // 2. Bleeding tick (Scratch = every 10s, Laceration = every 6s)
            if (st.bleeding) {
                st.bleedingTimer++;
                player.getWorld().spawnParticle(
                        Particle.DUST,
                        player.getLocation().add(0, 0.45, 0),
                        st.bleedingSeverity >= 2 ? 6 : 3, 0.2, 0.2, 0.2,
                        new Particle.DustOptions(Color.fromRGB(165, 0, 0), 1.3f)
                );
                int period = st.bleedingSeverity >= 2 ? 6 : 10;
                if (st.bleedingTimer >= period) {
                    st.bleedingTimer = 0;
                    player.damage(1.0);
                    player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT, 0.5f, 1.2f);
                    st.pushToast(Component.text(
                            st.bleedingSeverity >= 2 ? "Тяжка кровотеча! Терміново перев'яжіть рану!" : "Рана кровить — накладіть пов'язку.",
                            NamedTextColor.RED), 2400L);
                }
            }

            // 3. Pending wound infection from dirty bandage or untreated scratch/laceration
            if (st.woundInfectionDelay > 0 && st.plagueStage == 0) {
                st.woundInfectionDelay--;
                if (st.woundInfectionDelay == 0 && st.pendingInfectionRisk > 0) {
                    int risk = st.pendingInfectionRisk;
                    st.pendingInfectionRisk = 0;
                    if (random.nextInt(100) < risk) {
                        st.plagueStage = 1;
                        st.plagueTimer = 0;
                        player.sendMessage(Component.text("Рана загноїлася — чумні бацили проникли в кров...", NamedTextColor.DARK_RED));
                    }
                }
            }
            if (st.dirtyBandageTimer > 0) {
                st.dirtyBandageTimer--;
                if (st.dirtyBandageTimer == 0 && st.plagueStage == 0 && random.nextInt(100) < 25) {
                    st.plagueStage = 1;
                    st.plagueTimer = 0;
                    player.sendMessage(Component.text("Брудна тканина викликала чумний сепсис...", NamedTextColor.DARK_RED));
                }
            }

            // 4. Fracture & Splint recovery
            if (st.fracture) {
                if (st.splintRecoverySeconds > 0) {
                    boolean nearFire = isNearLitCampfire(player.getLocation(), cfg.campfireHealRadius);
                    st.splintRecoverySeconds -= nearFire ? 2 : 1;
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, false, false, false));
                    if (st.splintRecoverySeconds <= 0) {
                        st.fracture = false;
                        st.splintRecoverySeconds = 0;
                        player.removePotionEffect(PotionEffectType.SLOWNESS);
                        player.sendMessage(Component.text("Перелом остаточно зрісся!", NamedTextColor.GREEN));
                    }
                } else {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1, false, false, false));
                }
            }

            // 5. Panic in darkness
            int light = player.getLocation().getBlock().getLightLevel();
            if (light <= 2) {
                st.panicLevel = Math.min(100, st.panicLevel + 2);
                if (st.panicLevel >= 60 && random.nextInt(10) < 3) {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.5f, 0.5f);
                    st.pushToast(Component.text("Темрява давить на розум... Серце калатає.", NamedTextColor.DARK_GRAY), 2200L);
                }
                if (st.panicLevel >= 90) {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 40, 0, false, false, false));
                }
            } else {
                st.panicLevel = Math.max(0, st.panicLevel - 3);
            }

            // 6. Natural & Campfire healing when healthy & fed
            if (cfg.naturalRegenEnabled && !st.bleeding && st.plagueStage <= 1
                    && player.getFoodLevel() >= cfg.minFoodForRegen && st.thirst >= cfg.minThirstForRegen) {
                double maxHp = player.getAttribute(Attribute.MAX_HEALTH) != null
                        ? player.getAttribute(Attribute.MAX_HEALTH).getValue() : 20.0;
                if (player.getHealth() < maxHp && player.getHealth() > 0) {
                    st.regenTickCounter++;
                    boolean nearFire = isNearLitCampfire(player.getLocation(), cfg.campfireHealRadius);
                    int interval = nearFire ? cfg.campfireRegenIntervalSec : cfg.naturalRegenIntervalSec;
                    if (st.regenTickCounter >= interval) {
                        st.regenTickCounter = 0;
                        player.setHealth(Math.min(maxHp, player.getHealth() + 1.0));
                    }
                } else {
                    st.regenTickCounter = 0;
                }
            } else {
                st.regenTickCounter = 0;
            }

            // 7. Plague progression (4 phases, 100% PZ lethal on deep bite)
            tickPlague(player, st);
        }
    }

    private void tickPlague(Player player, PlayerSurvivalState st) {
        if (st.plagueStage <= 0) return;
        st.plagueTimer++;

        switch (st.plagueStage) {
            case 1 -> {
                if (st.plagueTimer % 18 == 0) {
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.4f, 0.5f);
                }
                if (st.plagueTimer >= cfg.plagueStage1Sec) {
                    st.plagueStage = 2;
                    st.plagueTimer = 0;
                    player.sendMessage(Component.text("У вас почалася сильна гарячка. Руки тремтять...", NamedTextColor.RED));
                }
            }
            case 2 -> {
                if (st.plagueTimer % 20 == 0) {
                    player.playSound(player.getLocation(), Sound.ENTITY_PIG_DEATH, 0.7f, 1.8f);
                    st.pushToast(Component.text("*Глухий кашель розноситься навколо...*", NamedTextColor.YELLOW), 2400L);
                    noiseBus.emitNoise(player, player.getLocation(), 20.0);
                }
                if (st.plagueTimer >= cfg.plagueStage2Sec) {
                    st.plagueStage = 3;
                    st.plagueTimer = 0;
                    player.sendMessage(Component.text("Свідомість туманиться. Ви чуєте примарні кроки за спиною...", NamedTextColor.DARK_RED));
                }
            }
            case 3 -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, false, false, false));
                if (st.plagueTimer % 16 == 0) {
                    player.playSound(player.getLocation().add(random.nextInt(3) - 1, 0, random.nextInt(3) - 1),
                            Sound.ENTITY_ZOMBIE_STEP, 0.7f, 0.9f);
                }
                if (st.plagueTimer % 32 == 0) {
                    player.playSound(player.getLocation(), Sound.ENTITY_ZOMBIE_AMBIENT, 0.6f, 0.7f);
                }
                if (st.plagueTimer >= cfg.plagueStage3Sec) {
                    st.plagueStage = 4;
                    st.plagueTimer = 0;
                    player.sendMessage(Component.text("Агонія. Тіло відмовляється слухатись...", NamedTextColor.DARK_RED));
                }
            }
            case 4 -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 40, 0, false, false, false));
                if (st.plagueTimer % 4 == 0) {
                    player.damage(2.0);
                }
            }
        }
    }

    public static boolean isNearLitCampfire(Location loc, double radius) {
        int r = (int) Math.ceil(radius);
        Block c = loc.getBlock();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    Block b = c.getRelative(dx, dy, dz);
                    if ((b.getType() == Material.CAMPFIRE || b.getType() == Material.SOUL_CAMPFIRE)
                            && b.getBlockData() instanceof Campfire cf && cf.isLit()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMonsterHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!(event.getDamager() instanceof Monster)) return;

        PlayerSurvivalState st = stateManager.get(player);
        st.combatTagUntil = System.currentTimeMillis() + cfg.combatTagSeconds * 1000L;

        // Trauma roll: Laceration vs Scratch
        int roll = random.nextInt(100);
        if (roll < cfg.lacerationChancePercent) {
            st.bleeding = true;
            st.bleedingSeverity = 2;
            st.pendingInfectionRisk = Math.max(st.pendingInfectionRisk, 22);
            st.woundInfectionDelay = 25;
            st.pushToast(Component.text("Глибока рвана рана! Сильна кровотеча!", NamedTextColor.RED), 3000L);
        } else if (!st.bleeding && roll < cfg.lacerationChancePercent + cfg.scratchChancePercent) {
            st.bleeding = true;
            st.bleedingSeverity = 1;
            st.pendingInfectionRisk = Math.max(st.pendingInfectionRisk, 10);
            st.woundInfectionDelay = 25;
            st.pushToast(Component.text("Вас подряпано! Відкрилася кровотеча.", NamedTextColor.RED), 2800L);
        }

        // Deep Bite check strictly from zombies
        if (event.getDamager() instanceof Zombie && st.plagueStage == 0) {
            int biteChance = cfg.deepBiteBaseChancePercent;
            if (event.getFinalDamage() >= 4.0 || player.getHealth() <= 10.0) {
                biteChance += cfg.deepBiteLowHpBonusPercent;
            }
            if (random.nextInt(100) < biteChance) {
                st.plagueStage = 1;
                st.plagueTimer = 0;
                st.bleeding = true;
                st.bleedingSeverity = 2;
                player.sendMessage(Component.text("ГЛИБОКИЙ УКУС! Трупний холод миттєво пронизав рану...", NamedTextColor.DARK_RED));
                st.pushToast(Component.text("УКУС МЕРЦЯ! Чума Фаза 1", NamedTextColor.DARK_RED), 3500L);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;

        if (event.getFinalDamage() >= cfg.fallFractureDamage) {
            PlayerSurvivalState st = stateManager.get(player);
            st.fracture = true;
            st.splintRecoverySeconds = 0;
            player.sendMessage(Component.text("Хрускіт! Перелом ноги. Накладіть дерев'яну шину!", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onUseMedicalItem(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        ItemStack item = event.getItem();
        if (item == null) return;
        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);

        if (CustomItems.isCustomItem(item, "clean_bandage")) {
            event.setCancelled(true);
            if (!st.bleeding && st.dirtyBandageTimer <= 0) {
                st.pushToast(Component.text("Немає активної кровотечі.", NamedTextColor.GRAY), 2000L);
                return;
            }
            boolean hadHeavy = st.bleedingSeverity >= 2;
            item.subtract(1);
            st.bleeding = false;
            st.bleedingSeverity = 0;
            st.bleedingTimer = 0;
            st.dirtyBandageTimer = 0;
            player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 1.0f);
            player.sendMessage(Component.text("Ви перев'язали рану чистою лляною пов'язкою.", NamedTextColor.GREEN));
            if (hadHeavy && random.nextInt(100) < 40) {
                player.getInventory().addItem(CustomItems.createDirtyBandage())
                        .values().forEach(l -> player.getWorld().dropItemNaturally(player.getLocation(), l));
            }
            return;
        }

        if (CustomItems.isCustomItem(item, "dirty_bandage")) {
            // Do not hijack cauldron boiling interaction when clicking a cauldron
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null
                    && event.getClickedBlock().getType().name().contains("CAULDRON")) {
                return;
            }
            event.setCancelled(true);
            if (!st.bleeding) {
                st.pushToast(Component.text("Немає активної кровотечі. Очистіть бинт у казані над вогнем!", NamedTextColor.GRAY), 2400L);
                return;
            }
            item.subtract(1);
            st.bleeding = false;
            st.bleedingSeverity = 0;
            st.bleedingTimer = 0;
            st.dirtyBandageTimer = 45; // 45s to sanitize or replace before sepsis roll
            player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 0.8f);
            player.sendMessage(Component.text("Ви наклали брудну пов'язку. Дезінфікуйте рану травами чи самогоном!", NamedTextColor.YELLOW));
            return;
        }

        if (CustomItems.isCustomItem(item, "splint")) {
            event.setCancelled(true);
            if (!st.fracture) {
                st.pushToast(Component.text("У вас немає перелому.", NamedTextColor.GRAY), 2000L);
                return;
            }
            if (st.splintRecoverySeconds > 0) {
                st.pushToast(Component.text("Шина вже накладена (" + st.splintRecoverySeconds + "с до зрощення).", NamedTextColor.YELLOW), 2200L);
                return;
            }
            item.subtract(1);
            st.splintRecoverySeconds = cfg.splintRecoverySeconds;
            player.removePotionEffect(PotionEffectType.SLOWNESS);
            player.playSound(player.getLocation(), Sound.BLOCK_WOOD_BREAK, 1.0f, 1.2f);
            player.sendMessage(Component.text("Шина зафіксована! Сповільнення зменшено, біля багаття нога зростеться вдвічі швидше.", NamedTextColor.GREEN));
            return;
        }

        if (CustomItems.isCustomItem(item, "herbal_poultice")) {
            event.setCancelled(true);
            item.subtract(1);
            st.pendingInfectionRisk = 0;
            st.woundInfectionDelay = 0;
            st.dirtyBandageTimer = 0;
            if (st.plagueStage > 0 && st.plagueStage < 4) {
                st.plagueTimer = Math.max(0, st.plagueTimer - 60);
            }
            player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 1.0f);
            player.sendMessage(Component.text("Березовий дьоготь і трави знезаразили рану й притупили біль.", NamedTextColor.DARK_GREEN));
            return;
        }

        if (CustomItems.isCustomItem(item, "moonshine")) {
            event.setCancelled(true);
            item.subtract(1);
            player.getInventory().addItem(new ItemStack(Material.GLASS_BOTTLE))
                    .values().forEach(l -> player.getWorld().dropItemNaturally(player.getLocation(), l));
            st.panicLevel = 0;
            st.pendingInfectionRisk = Math.max(0, st.pendingInfectionRisk - 18);
            st.dirtyBandageTimer = 0;
            st.temperature = Math.min(100.0, st.temperature + 12.0);
            player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 100, 0, false, false, false));
            player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 1.1f);
            player.sendMessage(Component.text("Міцний самогон знезаразив рани, зігрів тіло і розігнав страх.", NamedTextColor.GOLD));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrinkHerbalTea(PlayerItemConsumeEvent event) {
        ItemStack item = event.getItem();
        if (!CustomItems.isCustomItem(item, "herbal_tea")) return;

        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);
        st.thirst = Math.min(100.0, st.thirst + cfg.herbalTeaRestore);
        st.temperature = Math.min(100.0, st.temperature + 22.0);
        st.panicLevel = Math.max(0, st.panicLevel - 30);

        double maxHp = player.getAttribute(Attribute.MAX_HEALTH) != null
                ? player.getAttribute(Attribute.MAX_HEALTH).getValue() : 20.0;
        player.setHealth(Math.min(maxHp, player.getHealth() + 5.0));
        player.sendMessage(Component.text("Гарячий трав'яний відвар відновив сили та зігрів тіло.", NamedTextColor.GREEN));
    }
}
