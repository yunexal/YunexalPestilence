package com.yunexal.zomboid.anatomy;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.medical.MedicalManager;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class BodyHealthManager extends BukkitRunnable implements Listener, TabExecutor {

    public static final String GUI_TITLE = "Анатомічна Карта Тіла";

    private static final int SLOT_HEAD = 13;
    private static final int SLOT_LEFT_ARM = 20;
    private static final int SLOT_TORSO = 22;
    private static final int SLOT_RIGHT_ARM = 24;
    private static final int SLOT_LEFT_LEG = 30;
    private static final int SLOT_RIGHT_LEG = 32;

    private static final int SLOT_THIRST = 10;
    private static final int SLOT_TEMP = 19;
    private static final int SLOT_STAMINA = 28;
    private static final int SLOT_BLOOD = 16;
    private static final int SLOT_PAINKILLER = 25;
    private static final int SLOT_MED_SKILL = 34;

    private static final int SLOT_ACTION_INSPECT = 47;
    private static final int SLOT_ACTION_PAINKILLER = 49;
    private static final int SLOT_ACTION_TREAT_WORST = 51;

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final NoiseBus noiseBus;
    private final Random random = new Random();

    public BodyHealthManager(Plugin plugin, ZomboidConfig cfg, StateManager stateManager, NoiseBus noiseBus) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.noiseBus = noiseBus;
    }

    // =========================================================================
    // 1. 6-ZONE ANATOMICAL HIT & TRAUMA DISTRIBUTION
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (isExemptPlayer(player)) return;

        PlayerSurvivalState st = stateManager.get(player);
        EntityDamageEvent.DamageCause cause = event.getCause();

        if (cause == EntityDamageEvent.DamageCause.FALL) {
            int primaryLeg = random.nextBoolean()
                    ? PlayerSurvivalState.LIMB_LEFT_LEG
                    : PlayerSurvivalState.LIMB_RIGHT_LEG;
            int secondaryLeg = (primaryLeg == PlayerSurvivalState.LIMB_LEFT_LEG)
                    ? PlayerSurvivalState.LIMB_RIGHT_LEG
                    : PlayerSurvivalState.LIMB_LEFT_LEG;

            double legDefense = getZoneArmorDefense(player, primaryLeg);
            double limbLoss = Math.min(80.0, event.getFinalDamage() * 6.0 * (1.0 - legDefense * 0.5));
            st.limbHealth[primaryLeg] = Math.max(0.0, st.limbHealth[primaryLeg] - limbLoss);

            if (event.getFinalDamage() >= 5.0) {
                st.limbHealth[secondaryLeg] = Math.max(0.0, st.limbHealth[secondaryLeg] - limbLoss * 0.45);
            }

            if (player.getFallDistance() >= cfg.fallFractureDamage || event.getFinalDamage() >= cfg.fallFractureDamage) {
                st.limbWound[primaryLeg] = PlayerSurvivalState.WOUND_FRACTURE;
                st.limbSplinted[primaryLeg] = false;
                st.limbBandaged[primaryLeg] = false;
                st.fracture = true;
                st.splintRecoverySeconds = 0;

                player.playSound(player.getLocation(), Sound.ENTITY_SKELETON_HURT, 1.0f, 0.7f);
                player.playSound(player.getLocation(), Sound.BLOCK_BONE_BLOCK_BREAK, 1.0f, 0.8f);
                noiseBus.emitNoise(player, player.getLocation(), 10.0);

                String legName = getLimbNameUkr(primaryLeg);
                st.pushToast(Component.text("ПЕРЕЛОМ КІСТКИ (" + legName + ")! Накладіть шину в /health", NamedTextColor.RED), 3500L);
                player.sendMessage(Component.text("Хрускіт кістки! Ви зламали кінцівку («" + legName + "»). Використайте дерев'яну шину або відкрийте /health.", NamedTextColor.RED));
            }
            st.syncAggregateConditions();
            return;
        }

        if (cause == EntityDamageEvent.DamageCause.FIRE
                || cause == EntityDamageEvent.DamageCause.FIRE_TICK
                || cause == EntityDamageEvent.DamageCause.LAVA
                || cause == EntityDamageEvent.DamageCause.HOT_FLOOR
                || cause == EntityDamageEvent.DamageCause.CAMPFIRE) {

            int targetZone;
            if (cause == EntityDamageEvent.DamageCause.HOT_FLOOR || cause == EntityDamageEvent.DamageCause.CAMPFIRE) {
                targetZone = random.nextBoolean() ? PlayerSurvivalState.LIMB_LEFT_LEG : PlayerSurvivalState.LIMB_RIGHT_LEG;
            } else {
                targetZone = random.nextInt(6);
            }

            double defense = getZoneArmorDefense(player, targetZone);
            double burnDmg = Math.max(3.5, event.getFinalDamage() * 4.2) * (1.0 - defense * 0.5);
            st.limbHealth[targetZone] = Math.max(0.0, st.limbHealth[targetZone] - burnDmg);

            int burnChance = (cause == EntityDamageEvent.DamageCause.LAVA || cause == EntityDamageEvent.DamageCause.HOT_FLOOR) ? 75 : 35;
            if (random.nextInt(100) < burnChance) {
                int currentWound = st.limbWound[targetZone];
                if (currentWound == PlayerSurvivalState.WOUND_NONE || currentWound == PlayerSurvivalState.WOUND_SCRATCH) {
                    st.limbWound[targetZone] = PlayerSurvivalState.WOUND_BURN;
                    st.limbBandaged[targetZone] = false;
                    String zoneName = getLimbNameUkr(targetZone);
                    st.pushToast(Component.text("Термічний опік («" + zoneName + "»)! Обробіть дьогтем або бинтом.", NamedTextColor.GOLD), 2800L);
                }
            }
            st.syncAggregateConditions();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (isExemptPlayer(player)) return;

        PlayerSurvivalState st = stateManager.get(player);
        st.combatTagUntil = System.currentTimeMillis() + cfg.combatTagSeconds * 1000L;

        int zone = rollHitZone();
        double defense = getZoneArmorDefense(player, zone);

        double rawFinalDamage = Math.max(1.0, event.getFinalDamage());
        double zoneMultiplier = (zone == PlayerSurvivalState.LIMB_HEAD) ? 1.25 : 1.0;
        double limbLoss = Math.max(3.5, rawFinalDamage * 4.6 * zoneMultiplier) * (1.0 - defense);
        st.limbHealth[zone] = Math.max(0.0, st.limbHealth[zone] - limbLoss);

        if (!(event.getDamager() instanceof Monster)) {
            if (rawFinalDamage >= 6.0 && random.nextInt(100) < (int) (25 * (1.0 - defense))) {
                if (st.limbWound[zone] == PlayerSurvivalState.WOUND_NONE) {
                    st.limbWound[zone] = PlayerSurvivalState.WOUND_SCRATCH;
                    st.limbBandaged[zone] = false;
                }
            }
            st.syncAggregateConditions();
            return;
        }

        // Monster / Zombie melee trauma & blood contamination
        double bloodAdd = (5.0 + random.nextInt(8)) * (1.0 - defense * 0.5);
        st.bloodContamination = Math.min(100.0, st.bloodContamination + bloodAdd);

        String zoneName = getLimbNameUkr(zone);

        // 1. Roll for Zombie Deep Bite (mitigated by zone armor)
        if (event.getDamager() instanceof Zombie) {
            int baseBite = cfg.deepBiteBaseChancePercent;
            if (rawFinalDamage >= 4.0 || player.getHealth() <= 10.0) {
                baseBite += cfg.deepBiteLowHpBonusPercent;
            }
            int effectiveBiteChance = (int) Math.round(baseBite * (1.0 - defense * 0.75));
            if (random.nextInt(100) < effectiveBiteChance) {
                st.limbWound[zone] = PlayerSurvivalState.WOUND_BITE;
                st.limbBandaged[zone] = false;
                st.limbStitched[zone] = false;
                if (st.plagueStage == 0) {
                    st.plagueStage = 1;
                    st.plagueTimer = 0;
                }
                player.playSound(player.getLocation(), Sound.ENTITY_ZOMBIE_INFECT, 1.0f, 0.8f);
                st.pushToast(Component.text("УКУС ЗАРАЖЕНОГО («" + zoneName + "»)! Негайно обробіть рану!", NamedTextColor.DARK_RED), 3600L);
                player.sendMessage(Component.text("Зуби мерця прокусили тканину на зоні «" + zoneName + "»! Трупна отрута проникла в кров...", NamedTextColor.DARK_RED));
                st.syncAggregateConditions();
                return;
            }
        }

        // 2. Roll for Laceration vs Scratch (mitigated by zone armor)
        int effectiveLaceration = (int) Math.round(cfg.lacerationChancePercent * (1.0 - defense * 0.65));
        int effectiveScratch = (int) Math.round(cfg.scratchChancePercent * (1.0 - defense * 0.60));
        int woundRoll = random.nextInt(100);

        if (woundRoll < effectiveLaceration) {
            int current = st.limbWound[zone];
            if (current != PlayerSurvivalState.WOUND_BITE && current != PlayerSurvivalState.WOUND_FRACTURE) {
                st.limbWound[zone] = PlayerSurvivalState.WOUND_LACERATION;
                st.limbBandaged[zone] = false;
                st.limbStitched[zone] = false;
                st.pendingInfectionRisk = Math.max(st.pendingInfectionRisk, 22);
                st.woundInfectionDelay = Math.max(st.woundInfectionDelay, 25);

                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 0.9f, 0.7f);
                st.pushToast(Component.text("Глибока рвана рана («" + zoneName + "»)! Потрібні шви та пов'язка!", NamedTextColor.RED), 3200L);
                player.sendMessage(Component.text("Глибока рвана рана на зоні «" + zoneName + "»! Зашийте хірургічною голкою та перев'яжіть у /health.", NamedTextColor.RED));
            }
        } else if (woundRoll < effectiveLaceration + effectiveScratch) {
            if (st.limbWound[zone] == PlayerSurvivalState.WOUND_NONE) {
                st.limbWound[zone] = PlayerSurvivalState.WOUND_SCRATCH;
                st.limbBandaged[zone] = false;
                st.pendingInfectionRisk = Math.max(st.pendingInfectionRisk, 10);
                st.woundInfectionDelay = Math.max(st.woundInfectionDelay, 25);

                st.pushToast(Component.text("Подряпина («" + zoneName + "»)! Перев'яжіть рану в /health.", NamedTextColor.RED), 2800L);
            } else if (st.limbBandaged[zone] && random.nextInt(100) < 35) {
                st.limbBandaged[zone] = false;
                st.pushToast(Component.text("Удар зірвав пов'язку на зоні «" + zoneName + "»!", NamedTextColor.RED), 2500L);
            }
        }

        // Concussion feedback on heavy head strike
        if (zone == PlayerSurvivalState.LIMB_HEAD && rawFinalDamage >= 4.0 && defense < 0.35 && st.painkillerSeconds <= 0) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 80, 0, false, false, true));
            player.playSound(player.getLocation(), Sound.BLOCK_BELL_RESONATE, 0.5f, 1.9f);
        }

        st.syncAggregateConditions();
    }

    /**
     * Head (12%), Torso (32%), Left Arm (20%), Right Arm (20%), Left Leg (8%), Right Leg (8%).
     */
    private int rollHitZone() {
        int r = random.nextInt(100);
        if (r < 12) return PlayerSurvivalState.LIMB_HEAD;
        if (r < 44) return PlayerSurvivalState.LIMB_TORSO;
        if (r < 64) return PlayerSurvivalState.LIMB_LEFT_ARM;
        if (r < 84) return PlayerSurvivalState.LIMB_RIGHT_ARM;
        if (r < 92) return PlayerSurvivalState.LIMB_LEFT_LEG;
        return PlayerSurvivalState.LIMB_RIGHT_LEG;
    }

    private double getZoneArmorDefense(Player player, int zone) {
        PlayerInventory inv = player.getInventory();
        return switch (zone) {
            case PlayerSurvivalState.LIMB_HEAD -> getPieceDefense(inv.getHelmet());
            case PlayerSurvivalState.LIMB_TORSO -> getPieceDefense(inv.getChestplate());
            case PlayerSurvivalState.LIMB_LEFT_ARM, PlayerSurvivalState.LIMB_RIGHT_ARM ->
                    getPieceDefense(inv.getChestplate()) * 0.85;
            case PlayerSurvivalState.LIMB_LEFT_LEG, PlayerSurvivalState.LIMB_RIGHT_LEG -> {
                double legs = getPieceDefense(inv.getLeggings());
                double boots = getPieceDefense(inv.getBoots());
                yield Math.min(0.65, legs * 0.65 + boots * 0.35);
            }
            default -> 0.0;
        };
    }

    private double getPieceDefense(ItemStack item) {
        if (item == null || item.getType().isAir()) return 0.0;
        String name = item.getType().name();
        if (name.startsWith("NETHERITE_")) return 0.60;
        if (name.startsWith("DIAMOND_")) return 0.50;
        if (name.startsWith("IRON_")) return 0.40;
        if (name.startsWith("CHAINMAIL_") || name.startsWith("GOLDEN_")) return 0.30;
        if (name.startsWith("LEATHER_") || name.equals("TURTLE_HELMET")) return 0.20;
        return 0.10;
    }

    // =========================================================================
    // 2. BIOMECHANICAL PER-LIMB PENALTIES & PASSIVE HEALING (EVERY 1S)
    // =========================================================================

    @Override
    public void run() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isExemptPlayer(player)) continue;

            PlayerSurvivalState st = stateManager.get(player);

            // 1. Painkiller countdown
            if (st.painkillerSeconds > 0) {
                st.painkillerSeconds--;
                if (st.painkillerSeconds == 0) {
                    st.pushToast(Component.text("Дія макової настоянки минула. Біль повертається...", NamedTextColor.YELLOW), 2600L);
                }
            }

            // 2. Per-limb passive recovery & wound resolution
            boolean nearFire = MedicalManager.isNearLitCampfire(player.getLocation(), cfg.campfireHealRadius);
            int medLevel = Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_MEDICINE]);
            double medMult = 1.0 + (medLevel - 1) * 0.15;
            double fireMult = nearFire ? 1.8 : 1.0;
            boolean wellFed = player.getFoodLevel() >= cfg.minFoodForRegen && st.thirst >= cfg.minThirstForRegen;

            for (int i = 0; i < 6; i++) {
                int w = st.limbWound[i];
                boolean treated = st.limbBandaged[i] || st.limbStitched[i] || st.limbSplinted[i];

                if (w == PlayerSurvivalState.WOUND_NONE) {
                    if (st.limbHealth[i] < 100.0) {
                        double regen = (wellFed ? 0.45 : 0.18) * medMult * fireMult;
                        st.limbHealth[i] = Math.min(100.0, st.limbHealth[i] + regen);
                    }
                } else if (treated) {
                    double baseHeal = 0.32 * medMult * fireMult * (wellFed ? 1.25 : 0.75);
                    if (w == PlayerSurvivalState.WOUND_LACERATION && st.limbStitched[i] && st.limbBandaged[i]) {
                        baseHeal += 0.22 * medMult;
                    } else if (w == PlayerSurvivalState.WOUND_FRACTURE && st.limbSplinted[i]) {
                        baseHeal += 0.18 * fireMult;
                    }
                    st.limbHealth[i] = Math.min(100.0, st.limbHealth[i] + baseHeal);
                } else {
                    // Untreated deep wounds slowly degrade limb integrity down to 12%
                    if (w == PlayerSurvivalState.WOUND_LACERATION || w == PlayerSurvivalState.WOUND_BITE) {
                        st.limbHealth[i] = Math.max(12.0, st.limbHealth[i] - 0.15);
                    }
                }

                // Clear healed wounds once limbHealth >= 92.0
                if (st.limbHealth[i] >= 92.0 && w != PlayerSurvivalState.WOUND_NONE) {
                    if (w == PlayerSurvivalState.WOUND_SCRATCH || w == PlayerSurvivalState.WOUND_BURN) {
                        st.limbWound[i] = PlayerSurvivalState.WOUND_NONE;
                        st.limbBandaged[i] = false;
                        st.limbStitched[i] = false;
                        player.sendMessage(Component.text("Тканини на зоні «" + getLimbNameUkr(i) + "» успішно загоїлися!", NamedTextColor.GREEN));
                    } else if (w == PlayerSurvivalState.WOUND_LACERATION && st.limbStitched[i]) {
                        st.limbWound[i] = PlayerSurvivalState.WOUND_NONE;
                        st.limbBandaged[i] = false;
                        st.limbStitched[i] = false;
                        player.sendMessage(Component.text("Зашита рана на зоні «" + getLimbNameUkr(i) + "» повністю зрослася!", NamedTextColor.GREEN));
                    } else if (w == PlayerSurvivalState.WOUND_FRACTURE && st.limbSplinted[i] && st.splintRecoverySeconds <= 0) {
                        st.limbWound[i] = PlayerSurvivalState.WOUND_NONE;
                        st.limbSplinted[i] = false;
                        st.limbBandaged[i] = false;
                        st.fracture = false;
                        player.sendMessage(Component.text("Перелом кістки («" + getLimbNameUkr(i) + "») остаточно зрісся!", NamedTextColor.GREEN));
                    }
                }

                // Sync fracture completion if splint timer finished in MedicalManager
                if (w == PlayerSurvivalState.WOUND_FRACTURE && st.limbSplinted[i] && !st.fracture && st.splintRecoverySeconds <= 0) {
                    st.limbWound[i] = PlayerSurvivalState.WOUND_NONE;
                    st.limbSplinted[i] = false;
                    st.limbHealth[i] = Math.max(st.limbHealth[i], 85.0);
                }
            }

            st.syncAggregateConditions();

            // 3. Biomechanical localized penalties when not under painkillers
            if (st.painkillerSeconds <= 0) {
                applyBiomechanicalPenalties(player, st);
            }
        }
    }

    private void applyBiomechanicalPenalties(Player player, PlayerSurvivalState st) {
        // Right Arm: weapon swing fatigue
        double rArmHp = st.limbHealth[PlayerSurvivalState.LIMB_RIGHT_ARM];
        int rArmWound = st.limbWound[PlayerSurvivalState.LIMB_RIGHT_ARM];
        if (rArmHp < 60.0
                || rArmWound == PlayerSurvivalState.WOUND_LACERATION
                || rArmWound == PlayerSurvivalState.WOUND_FRACTURE) {
            int amp = (rArmHp < 30.0 || (rArmWound == PlayerSurvivalState.WOUND_FRACTURE && !st.limbSplinted[PlayerSurvivalState.LIMB_RIGHT_ARM])) ? 1 : 0;
            player.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 45, amp, false, false, true));
        } else if (st.limbHealth[PlayerSurvivalState.LIMB_LEFT_ARM] < 45.0
                || st.limbWound[PlayerSurvivalState.LIMB_LEFT_ARM] == PlayerSurvivalState.WOUND_FRACTURE) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 45, 0, false, false, true));
        }

        // Left Leg / Right Leg: movement slowness & limping
        double lLegHp = st.limbHealth[PlayerSurvivalState.LIMB_LEFT_LEG];
        double rLegHp = st.limbHealth[PlayerSurvivalState.LIMB_RIGHT_LEG];
        boolean lLegUnsplintedFrac = st.limbWound[PlayerSurvivalState.LIMB_LEFT_LEG] == PlayerSurvivalState.WOUND_FRACTURE
                && !st.limbSplinted[PlayerSurvivalState.LIMB_LEFT_LEG];
        boolean rLegUnsplintedFrac = st.limbWound[PlayerSurvivalState.LIMB_RIGHT_LEG] == PlayerSurvivalState.WOUND_FRACTURE
                && !st.limbSplinted[PlayerSurvivalState.LIMB_RIGHT_LEG];

        if (lLegHp < 60.0 || rLegHp < 60.0 || lLegUnsplintedFrac || rLegUnsplintedFrac) {
            boolean severeLimp = lLegUnsplintedFrac || rLegUnsplintedFrac
                    || lLegHp < 30.0 || rLegHp < 30.0
                    || (lLegHp < 55.0 && rLegHp < 55.0);
            int slowAmp = severeLimp ? 1 : 0;
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 45, slowAmp, false, false, true));
        }

        // Head: periodic brief nausea & concussion ringing sound
        if (st.limbHealth[PlayerSurvivalState.LIMB_HEAD] < 50.0
                || st.limbWound[PlayerSurvivalState.LIMB_HEAD] == PlayerSurvivalState.WOUND_FRACTURE) {
            if (random.nextInt(12) == 0) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 80, 0, false, false, true));
                player.playSound(player.getLocation(), Sound.BLOCK_BELL_RESONATE, 0.45f, 1.95f);
                st.pushToast(Component.text("Контузія голови: у вухах дзвенить, зір пливе...", NamedTextColor.GRAY), 2400L);
            }
        }
    }

    // =========================================================================
    // 3. DIRECT ITEM USE & INTERACTIVE 54-SLOT ANATOMICAL ATLAS GUI
    // =========================================================================

    public void openAnatomyGui(Player player) {
        PlayerSurvivalState st = stateManager.get(player);
        Inventory inv = Bukkit.createInventory(null, 54, Component.text(GUI_TITLE, NamedTextColor.DARK_RED, TextDecoration.BOLD));

        ItemStack borderPane = createFillerPane(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack bgPane = createFillerPane(Material.GRAY_STAINED_GLASS_PANE);
        for (int i = 0; i < 54; i++) {
            int row = i / 9;
            int col = i % 9;
            if (row == 0 || row == 5 || col == 0 || col == 8) {
                inv.setItem(i, borderPane);
            } else {
                inv.setItem(i, bgPane);
            }
        }

        // 6 Human Silhouette Slots
        inv.setItem(SLOT_HEAD, buildLimbIcon(st, PlayerSurvivalState.LIMB_HEAD));
        inv.setItem(SLOT_TORSO, buildLimbIcon(st, PlayerSurvivalState.LIMB_TORSO));
        inv.setItem(SLOT_LEFT_ARM, buildLimbIcon(st, PlayerSurvivalState.LIMB_LEFT_ARM));
        inv.setItem(SLOT_RIGHT_ARM, buildLimbIcon(st, PlayerSurvivalState.LIMB_RIGHT_ARM));
        inv.setItem(SLOT_LEFT_LEG, buildLimbIcon(st, PlayerSurvivalState.LIMB_LEFT_LEG));
        inv.setItem(SLOT_RIGHT_LEG, buildLimbIcon(st, PlayerSurvivalState.LIMB_RIGHT_LEG));

        // Physiology Summary Slots
        inv.setItem(SLOT_THIRST, buildThirstSummary(st));
        inv.setItem(SLOT_TEMP, buildTemperatureSummary(st));
        inv.setItem(SLOT_STAMINA, buildStaminaSummary(st));
        inv.setItem(SLOT_BLOOD, buildBloodSummary(st));
        inv.setItem(SLOT_PAINKILLER, buildAnalgesiaSummary(st));
        inv.setItem(SLOT_MED_SKILL, buildMedicineSkillSummary(st));

        // Bottom Row Quick Action Buttons
        inv.setItem(SLOT_ACTION_INSPECT, buildActionButton(
                Material.SPYGLASS,
                "Повний огляд",
                NamedTextColor.AQUA,
                "Перевірити пульс, ризик зараження та стан швів",
                "Виводить детальний медичний звіт у чат",
                "Натисніть для проведення огляду"
        ));

        inv.setItem(SLOT_ACTION_PAINKILLER, buildActionButton(
                Material.DRAGON_BREATH,
                "Прийняти макову настоянку",
                NamedTextColor.LIGHT_PURPLE,
                "Миттєво блокує біль та штрафи кінцівок на 90с",
                "Поточне знеболення: " + (st.painkillerSeconds > 0 ? st.painkillerSeconds + "с" : "Немає"),
                "Натисніть (витрачає Макову настоянку з інвентарю)"
        ));

        inv.setItem(SLOT_ACTION_TREAT_WORST, buildActionButton(
                Material.PAPER,
                "Обробити найтяжчу рану",
                NamedTextColor.GREEN,
                "Автоматично обирає найбільш ушкоджену кінцівку",
                "Накладає шину, шви, чистий бинт або дьоготь",
                "Натисніть для екстреної самодопомоги"
        ));

        player.openInventory(inv);
    }

    private ItemStack buildLimbIcon(PlayerSurvivalState st, int zone) {
        double hp = st.limbHealth[zone];
        int wound = st.limbWound[zone];
        boolean bandaged = st.limbBandaged[zone];
        boolean stitched = st.limbStitched[zone];
        boolean splinted = st.limbSplinted[zone];

        Material mat = switch (zone) {
            case PlayerSurvivalState.LIMB_HEAD -> (hp < 35.0 || wound == PlayerSurvivalState.WOUND_BITE)
                    ? Material.SKELETON_SKULL : Material.PLAYER_HEAD;
            case PlayerSurvivalState.LIMB_TORSO -> Material.LEATHER_CHESTPLATE;
            case PlayerSurvivalState.LIMB_LEFT_ARM -> Material.SHIELD;
            case PlayerSurvivalState.LIMB_RIGHT_ARM -> Material.IRON_SWORD;
            case PlayerSurvivalState.LIMB_LEFT_LEG -> Material.LEATHER_LEGGINGS;
            case PlayerSurvivalState.LIMB_RIGHT_LEG -> Material.LEATHER_BOOTS;
            default -> Material.PAPER;
        };

        NamedTextColor titleColor;
        if (wound == PlayerSurvivalState.WOUND_BITE || hp < 25.0) {
            titleColor = NamedTextColor.DARK_RED;
        } else if (wound != PlayerSurvivalState.WOUND_NONE || hp < 60.0) {
            titleColor = (bandaged || stitched || splinted) ? NamedTextColor.YELLOW : NamedTextColor.RED;
        } else if (hp < 85.0) {
            titleColor = NamedTextColor.GOLD;
        } else {
            titleColor = NamedTextColor.GREEN;
        }

        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof LeatherArmorMeta leatherMeta) {
            if (hp >= 80.0 && wound == PlayerSurvivalState.WOUND_NONE) {
                leatherMeta.setColor(Color.fromRGB(65, 185, 80));
            } else if (hp >= 50.0 && (bandaged || stitched || splinted || wound == PlayerSurvivalState.WOUND_NONE)) {
                leatherMeta.setColor(Color.fromRGB(220, 175, 45));
            } else {
                leatherMeta.setColor(Color.fromRGB(175, 35, 35));
            }
        }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP, ItemFlag.HIDE_DYE);
        meta.displayName(Component.text("Зона: " + getLimbNameUkr(zone), titleColor)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Цілісність: ", NamedTextColor.GRAY)
                .append(Component.text(String.format("%.0f%% ", hp), titleColor))
                .append(Component.text(buildProgressBar(hp), titleColor))
                .decoration(TextDecoration.ITALIC, false));

        NamedTextColor woundColor = (wound == PlayerSurvivalState.WOUND_NONE) ? NamedTextColor.GREEN : NamedTextColor.RED;
        lore.add(Component.text("Поточна травма: ", NamedTextColor.GRAY)
                .append(Component.text(getWoundNameUkr(wound), woundColor))
                .decoration(TextDecoration.ITALIC, false));

        lore.add(Component.text("Статус обробки: ", NamedTextColor.GRAY)
                .append(Component.text(getTreatmentStatusUkr(bandaged, stitched, splinted),
                        (bandaged || stitched || splinted) ? NamedTextColor.AQUA : NamedTextColor.WHITE))
                .decoration(TextDecoration.ITALIC, false));

        lore.add(Component.empty());
        lore.add(Component.text("Біомеханічний вплив:", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("• " + getBiomechanicalDescriptionUkr(zone, hp, wound, splinted), NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false));

        lore.add(Component.empty());
        lore.add(Component.text("ЛКМ — Перев'язати / Накласти шину", NamedTextColor.YELLOW)
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("ПКМ — Зашити голкою / Обробити дьогтем", NamedTextColor.AQUA)
                .decoration(TextDecoration.ITALIC, false));

        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildThirstSummary(PlayerSurvivalState st) {
        ItemStack item = new ItemStack(Material.POTION);
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof PotionMeta pm) {
            pm.setBasePotionType(PotionType.WATER);
            pm.setColor(Color.fromRGB(60, 175, 250));
            pm.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        }
        NamedTextColor col = st.thirst < 30.0 ? NamedTextColor.RED : NamedTextColor.AQUA;
        meta.displayName(Component.text("Фізіологія: Спрага", col).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = List.of(
                Component.text("Водний баланс: " + (int) st.thirst + "% " + buildProgressBar(st.thirst), col).decoration(TextDecoration.ITALIC, false),
                Component.text("Калорії: " + (int) st.calories + " ккал", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text(st.thirst >= cfg.minThirstForRegen ? "Організм достатньо зволожений для регенерації" : "Зневоднення блокує загоєння тканин!", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        );
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildTemperatureSummary(PlayerSurvivalState st) {
        ItemStack item = new ItemStack(Material.CAMPFIRE);
        ItemMeta meta = item.getItemMeta();
        NamedTextColor col = st.temperature < cfg.coldThreshold ? NamedTextColor.AQUA : NamedTextColor.GOLD;
        meta.displayName(Component.text("Фізіологія: Тепло", col).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = List.of(
                Component.text("Температура тіла: " + (int) st.temperature + "% " + buildProgressBar(st.temperature), col).decoration(TextDecoration.ITALIC, false),
                Component.text(st.temperature < cfg.coldThreshold ? "Переохолодження! Знайдіть вогнище або одяг" : "Комфортний тепловий баланс", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Біля багаття рани та переломи гояться вдвічі швидше", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        );
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildStaminaSummary(PlayerSurvivalState st) {
        ItemStack item = new ItemStack(Material.FEATHER);
        ItemMeta meta = item.getItemMeta();
        NamedTextColor col = st.stamina < 30.0 ? NamedTextColor.RED : NamedTextColor.GREEN;
        meta.displayName(Component.text("Фізіологія: Витривалість", col).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = List.of(
                Component.text("Запас сил: " + (int) st.stamina + "% " + buildProgressBar(st.stamina), col).decoration(TextDecoration.ITALIC, false),
                Component.text("Втома: " + (int) st.fatigue + "% | Вага: " + String.format("%.1f/%.1f кг", st.carryWeightKg, st.maxWeightKg), NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Контролюйте вагу спорядження у бою", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        );
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildBloodSummary(PlayerSurvivalState st) {
        ItemStack item = new ItemStack(Material.REDSTONE);
        ItemMeta meta = item.getItemMeta();
        NamedTextColor col = st.bloodContamination > 40.0 ? NamedTextColor.DARK_RED : NamedTextColor.GREEN;
        meta.displayName(Component.text("Гігієна: Кров на одязі", col).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = List.of(
                Component.text("Забруднення кров'ю: " + (int) st.bloodContamination + "%", col).decoration(TextDecoration.ITALIC, false),
                Component.text("Ризик інфекції рани: " + st.pendingInfectionRisk + "%", st.pendingInfectionRisk > 0 ? NamedTextColor.RED : NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Використайте Лужне мило біля води або казана", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        );
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildAnalgesiaSummary(PlayerSurvivalState st) {
        ItemStack item = new ItemStack(Material.POPPY);
        ItemMeta meta = item.getItemMeta();
        NamedTextColor col = st.painkillerSeconds > 0 ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.GRAY;
        meta.displayName(Component.text("Стан: Знеболення", col).decoration(TextDecoration.ITALIC, false));
        String plagueText = st.plagueStage == 0 ? "Чиста кров" : "Чума (Фаза " + st.plagueStage + "/4)";
        List<Component> lore = List.of(
                Component.text("Аналгетик: " + (st.painkillerSeconds > 0 ? "Активний (" + st.painkillerSeconds + "с)" : "Не діє"), col).decoration(TextDecoration.ITALIC, false),
                Component.text("Паніка: " + st.panicLevel + "% | Кров: " + plagueText, st.plagueStage > 0 ? NamedTextColor.DARK_RED : NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Макова настоянка тимчасово знімає штрафи болю", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        );
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildMedicineSkillSummary(PlayerSurvivalState st) {
        ItemStack item = new ItemStack(Material.BOOK);
        ItemMeta meta = item.getItemMeta();
        int lvl = st.skillLevels[PlayerSurvivalState.SKILL_MEDICINE];
        double xp = st.skillXp[PlayerSurvivalState.SKILL_MEDICINE];
        int bonusPct = (lvl - 1) * 15;
        meta.displayName(Component.text("Польова Медицина (Рівень " + lvl + ")", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = List.of(
                Component.text("Досвід навички: " + (int) xp + " XP", NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false),
                Component.text("Бонус швидкості загоєння: +" + bonusPct + "%", NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false),
                Component.text("Кожна перев'язка та шов підвищують майстерність", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        );
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildActionButton(Material mat, String title, NamedTextColor color, String... lines) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        meta.displayName(Component.text(title, color).decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.BOLD, true));
        List<Component> lore = new ArrayList<>(lines.length);
        for (int i = 0; i < lines.length; i++) {
            NamedTextColor lc = (i == lines.length - 1) ? NamedTextColor.YELLOW : NamedTextColor.GRAY;
            lore.add(Component.text(lines[i], lc).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack createFillerPane(Material mat) {
        ItemStack pane = new ItemStack(mat);
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(Component.text(" "));
        pane.setItemMeta(meta);
        return pane;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String plainTitle = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        if (!plainTitle.contains(GUI_TITLE)) return;

        event.setCancelled(true);
        if (event.getClickedInventory() == null || !event.getClickedInventory().equals(event.getView().getTopInventory())) {
            return;
        }

        int slot = event.getSlot();
        PlayerSurvivalState st = stateManager.get(player);

        int zone = mapSlotToZone(slot);
        if (zone != -1) {
            handleLimbSlotClick(player, st, zone, event.isLeftClick(), event.isRightClick());
            return;
        }

        if (slot == SLOT_ACTION_INSPECT) {
            sendDetailedDiagnosticReport(player, st);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 0.8f, 0.6f);
            return;
        }

        if (slot == SLOT_ACTION_PAINKILLER) {
            if (consumeCustomItem(player, "painkiller_tincture")) {
                applyPainkillerEffect(player, st);
                openAnatomyGui(player);
            } else {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                player.sendMessage(Component.text("У вашому інвентарі немає Макової настоянки!", NamedTextColor.RED));
            }
            return;
        }

        if (slot == SLOT_ACTION_TREAT_WORST) {
            if (treatMostSevereWound(player, st)) {
                openAnatomyGui(player);
            } else {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
            }
        }
    }

    private void handleLimbSlotClick(Player player, PlayerSurvivalState st, int zone, boolean leftClick, boolean rightClick) {
        int wound = st.limbWound[zone];
        String zoneName = getLimbNameUkr(zone);

        if (leftClick) {
            // Left-Click: Bandage or Splint
            if (wound == PlayerSurvivalState.WOUND_FRACTURE && !st.limbSplinted[zone]) {
                if (consumeCustomItem(player, "splint")) {
                    st.limbSplinted[zone] = true;
                    st.splintRecoverySeconds = cfg.splintRecoverySeconds;
                    st.limbHealth[zone] = Math.min(100.0, st.limbHealth[zone] + 6.0);
                    player.removePotionEffect(PotionEffectType.SLOWNESS);
                    grantMedicineXp(player, st, 15.0);
                    st.syncAggregateConditions();
                    player.playSound(player.getLocation(), Sound.BLOCK_WOOD_PLACE, 1.0f, 1.2f);
                    player.sendMessage(Component.text("Ви наклали дерев'яну шину на зону «" + zoneName + "» (+15 XP Медицини).", NamedTextColor.GREEN));
                    openAnatomyGui(player);
                    return;
                } else {
                    player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                    player.sendMessage(Component.text("Для фіксації перелому («" + zoneName + "») потрібна Дерев'яна шина!", NamedTextColor.RED));
                    return;
                }
            }

            if (st.limbBandaged[zone] && st.dirtyBandageTimer <= 0) {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.2f);
                player.sendMessage(Component.text("Зона «" + zoneName + "» вже перев'язана чистою пов'язкою.", NamedTextColor.GRAY));
                return;
            }

            if (wound == PlayerSurvivalState.WOUND_NONE && st.limbHealth[zone] >= 95.0) {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.2f);
                player.sendMessage(Component.text("Зона «" + zoneName + "» не потребує перев'язки.", NamedTextColor.GRAY));
                return;
            }

            if (consumeCustomItem(player, "clean_bandage")) {
                st.limbBandaged[zone] = true;
                st.dirtyBandageTimer = 0;
                st.limbHealth[zone] = Math.min(100.0, st.limbHealth[zone] + 6.0);
                grantMedicineXp(player, st, 15.0);
                st.syncAggregateConditions();
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 1.1f);
                player.sendMessage(Component.text("Ви перев'язали «" + zoneName + "» чистою лляною пов'язкою (+15 XP Медицини).", NamedTextColor.GREEN));
                openAnatomyGui(player);
            } else if (consumeCustomItem(player, "dirty_bandage")) {
                st.limbBandaged[zone] = true;
                st.dirtyBandageTimer = Math.max(st.dirtyBandageTimer, 45);
                st.limbHealth[zone] = Math.min(100.0, st.limbHealth[zone] + 3.0);
                grantMedicineXp(player, st, 15.0);
                st.syncAggregateConditions();
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 0.8f);
                player.sendMessage(Component.text("Ви наклали брудну пов'язку на «" + zoneName + "». Негайно обробіть рану дьогтем або самогоном!", NamedTextColor.YELLOW));
                openAnatomyGui(player);
            } else {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                player.sendMessage(Component.text("У вас немає Чистої або Брудної пов'язки в інвентарі!", NamedTextColor.RED));
            }
            return;
        }

        if (rightClick) {
            // Right-Click: Suture with Surgical Needle or Disinfect with Herbal Poultice
            if ((wound == PlayerSurvivalState.WOUND_LACERATION || wound == PlayerSurvivalState.WOUND_BITE) && !st.limbStitched[zone]) {
                if (consumeCustomItem(player, "surgical_needle")) {
                    sutureLimb(player, st, zone);
                    openAnatomyGui(player);
                    return;
                }
            }

            if (consumeCustomItem(player, "herbal_poultice")) {
                st.pendingInfectionRisk = 0;
                st.woundInfectionDelay = 0;
                st.dirtyBandageTimer = 0;
                st.limbHealth[zone] = Math.min(100.0, st.limbHealth[zone] + 8.0);
                if (wound == PlayerSurvivalState.WOUND_BURN) {
                    st.limbBandaged[zone] = true;
                }
                if (st.plagueStage > 0 && st.plagueStage < 4) {
                    st.plagueTimer = Math.max(0, st.plagueTimer - 60);
                }
                grantMedicineXp(player, st, 15.0);
                st.syncAggregateConditions();
                player.playSound(player.getLocation(), Sound.ITEM_BONE_MEAL_USE, 1.0f, 0.9f);
                player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 0.8f, 1.2f);
                player.sendMessage(Component.text("Ви обробили зону «" + zoneName + "» березовим дьогтем з травами (+15 XP Медицини).", NamedTextColor.DARK_GREEN));
                openAnatomyGui(player);
                return;
            }

            if ((wound == PlayerSurvivalState.WOUND_LACERATION || wound == PlayerSurvivalState.WOUND_BITE) && !st.limbStitched[zone]) {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                player.sendMessage(Component.text("Для зашивання глибокої рани («" + zoneName + "») потрібна Хірургічна голка з ниткою або Березовий дьоготь!", NamedTextColor.RED));
            } else {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
                player.sendMessage(Component.text("У вас немає Березового дьогтю з травами або Хірургічної голки для обробки «" + zoneName + "»!", NamedTextColor.RED));
            }
        }
    }

    private boolean treatMostSevereWound(Player player, PlayerSurvivalState st) {
        // Priority 1: Un-splinted fracture
        for (int i = 0; i < 6; i++) {
            if (st.limbWound[i] == PlayerSurvivalState.WOUND_FRACTURE && !st.limbSplinted[i]) {
                if (consumeCustomItem(player, "splint")) {
                    st.limbSplinted[i] = true;
                    st.splintRecoverySeconds = cfg.splintRecoverySeconds;
                    st.limbHealth[i] = Math.min(100.0, st.limbHealth[i] + 6.0);
                    player.removePotionEffect(PotionEffectType.SLOWNESS);
                    grantMedicineXp(player, st, 15.0);
                    st.syncAggregateConditions();
                    player.playSound(player.getLocation(), Sound.BLOCK_WOOD_PLACE, 1.0f, 1.2f);
                    player.sendMessage(Component.text("Екстрена допомога: накладено шину на «" + getLimbNameUkr(i) + "» (+15 XP Медицини).", NamedTextColor.GREEN));
                    return true;
                }
            }
        }

        // Priority 2: Un-stitched Laceration
        for (int i = 0; i < 6; i++) {
            if (st.limbWound[i] == PlayerSurvivalState.WOUND_LACERATION && !st.limbStitched[i]) {
                if (consumeCustomItem(player, "surgical_needle")) {
                    sutureLimb(player, st, i);
                    return true;
                }
            }
        }

        // Priority 3: Un-bandaged bleeding/burned limb (lowest health first)
        int worstZone = -1;
        double lowestHp = 101.0;
        for (int i = 0; i < 6; i++) {
            if (st.limbWound[i] != PlayerSurvivalState.WOUND_NONE && !st.limbBandaged[i] && st.limbHealth[i] < lowestHp) {
                lowestHp = st.limbHealth[i];
                worstZone = i;
            }
        }

        if (worstZone != -1) {
            if (consumeCustomItem(player, "clean_bandage")) {
                st.limbBandaged[worstZone] = true;
                st.dirtyBandageTimer = 0;
                st.limbHealth[worstZone] = Math.min(100.0, st.limbHealth[worstZone] + 6.0);
                grantMedicineXp(player, st, 15.0);
                st.syncAggregateConditions();
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 1.1f);
                player.sendMessage(Component.text("Екстрена допомога: перев'язано «" + getLimbNameUkr(worstZone) + "» чистою пов'язкою (+15 XP Медицини).", NamedTextColor.GREEN));
                return true;
            }
            if (consumeCustomItem(player, "herbal_poultice")) {
                st.limbBandaged[worstZone] = true;
                st.pendingInfectionRisk = 0;
                st.dirtyBandageTimer = 0;
                st.limbHealth[worstZone] = Math.min(100.0, st.limbHealth[worstZone] + 8.0);
                grantMedicineXp(player, st, 15.0);
                st.syncAggregateConditions();
                player.playSound(player.getLocation(), Sound.ITEM_BONE_MEAL_USE, 1.0f, 1.0f);
                player.sendMessage(Component.text("Екстрена допомога: оброблено «" + getLimbNameUkr(worstZone) + "» березовим дьогтем (+15 XP Медицини).", NamedTextColor.DARK_GREEN));
                return true;
            }
            if (consumeCustomItem(player, "dirty_bandage")) {
                st.limbBandaged[worstZone] = true;
                st.dirtyBandageTimer = Math.max(st.dirtyBandageTimer, 45);
                st.limbHealth[worstZone] = Math.min(100.0, st.limbHealth[worstZone] + 3.0);
                grantMedicineXp(player, st, 15.0);
                st.syncAggregateConditions();
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 0.8f);
                player.sendMessage(Component.text("Екстрена допомога: перев'язано «" + getLimbNameUkr(worstZone) + "» брудною пов'язкою (+15 XP Медицини).", NamedTextColor.YELLOW));
                return true;
            }
        }

        player.sendMessage(Component.text("Немає необроблених ран або відповідних медикаментів у інвентарі.", NamedTextColor.GRAY));
        return false;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerInteractMedical(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        ItemStack item = event.getItem();
        if (item == null || item.getType().isAir()) return;

        String id = CustomItems.getItemId(item);
        if (id == null) return;

        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);

        switch (id) {
            case "medical_manual" -> {
                event.setCancelled(true);
                player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1.0f, 1.0f);
                openAnatomyGui(player);
            }
            case "surgical_needle" -> {
                event.setCancelled(true);
                int targetZone = findLimbNeedingSuture(st);
                if (targetZone == -1) {
                    st.pushToast(Component.text("Немає рваних ран для накладання швів. Відкрито карту тіла.", NamedTextColor.YELLOW), 2400L);
                    openAnatomyGui(player);
                    return;
                }
                item.subtract(1);
                sutureLimb(player, st, targetZone);
            }
            case "painkiller_tincture" -> {
                event.setCancelled(true);
                item.subtract(1);
                player.getInventory().addItem(new ItemStack(Material.GLASS_BOTTLE))
                        .values().forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
                applyPainkillerEffect(player, st);
            }
            case "clean_bandage", "dirty_bandage" -> {
                if (id.equals("dirty_bandage") && event.getAction() == Action.RIGHT_CLICK_BLOCK
                        && event.getClickedBlock() != null
                        && event.getClickedBlock().getType().name().contains("CAULDRON")) {
                    return;
                }
                // Synchronize per-limb bandage state before MedicalManager processes aggregate bleeding
                boolean anyUpdated = false;
                for (int i = 0; i < 6; i++) {
                    int w = st.limbWound[i];
                    if ((w == PlayerSurvivalState.WOUND_SCRATCH || w == PlayerSurvivalState.WOUND_LACERATION
                            || w == PlayerSurvivalState.WOUND_BITE || w == PlayerSurvivalState.WOUND_BURN)
                            && !st.limbBandaged[i]) {
                        st.limbBandaged[i] = true;
                        st.limbHealth[i] = Math.min(100.0, st.limbHealth[i] + 5.0);
                        anyUpdated = true;
                    }
                }
                if (anyUpdated) {
                    grantMedicineXp(player, st, 15.0);
                }
            }
            case "splint" -> {
                boolean anySplinted = false;
                for (int i = 0; i < 6; i++) {
                    if (st.limbWound[i] == PlayerSurvivalState.WOUND_FRACTURE && !st.limbSplinted[i]) {
                        st.limbSplinted[i] = true;
                        st.limbHealth[i] = Math.min(100.0, st.limbHealth[i] + 5.0);
                        anySplinted = true;
                    }
                }
                if (anySplinted) {
                    grantMedicineXp(player, st, 15.0);
                }
            }
            case "herbal_poultice" -> {
                for (int i = 0; i < 6; i++) {
                    if (st.limbHealth[i] < 100.0) {
                        st.limbHealth[i] = Math.min(100.0, st.limbHealth[i] + 5.0);
                    }
                    if (st.limbWound[i] == PlayerSurvivalState.WOUND_BURN) {
                        st.limbBandaged[i] = true;
                    }
                }
                grantMedicineXp(player, st, 15.0);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsumePainkiller(PlayerItemConsumeEvent event) {
        if (!CustomItems.isCustomItem(event.getItem(), "painkiller_tincture")) return;
        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);
        applyPainkillerEffect(player, st);
    }

    private void sutureLimb(Player player, PlayerSurvivalState st, int zone) {
        st.limbStitched[zone] = true;
        st.limbHealth[zone] = Math.min(100.0, st.limbHealth[zone] + 10.0);
        grantMedicineXp(player, st, 15.0);
        st.syncAggregateConditions();

        player.playSound(player.getLocation(), Sound.ENTITY_SHEEP_SHEAR, 0.8f, 1.5f);
        player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 1.3f);

        String zoneName = getLimbNameUkr(zone);
        if (st.painkillerSeconds <= 0) {
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT, 0.6f, 1.1f);
            noiseBus.emitNoise(player, player.getLocation(), 8.0);
            player.sendMessage(Component.text("Ви крізь біль наклали хірургічні шви на зону «" + zoneName + "» (+15 XP Медицини). Накладіть зверху пов'язку!", NamedTextColor.AQUA));
        } else {
            player.sendMessage(Component.text("Під дією знеболювального ви акуратно наклали шви на зону «" + zoneName + "» (+15 XP Медицини).", NamedTextColor.AQUA));
        }
        st.pushToast(Component.text("Накладено шви: " + zoneName + " (+15 XP Медицини)", NamedTextColor.AQUA), 2800L);
    }

    private void applyPainkillerEffect(Player player, PlayerSurvivalState st) {
        st.painkillerSeconds = Math.max(st.painkillerSeconds, 90);
        st.panicLevel = Math.max(0, st.panicLevel - 25);
        player.removePotionEffect(PotionEffectType.MINING_FATIGUE);
        player.removePotionEffect(PotionEffectType.SLOWNESS);
        player.removePotionEffect(PotionEffectType.NAUSEA);
        grantMedicineXp(player, st, 15.0);

        player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 1.15f);
        st.pushToast(Component.text("Макова настоянка: біль та штрафи заблоковано на 90с!", NamedTextColor.LIGHT_PURPLE), 3000L);
        player.sendMessage(Component.text("Ви прийняли макову настоянку. Біль притупився, штрафи поранень знято на 90 секунд (+15 XP Медицини).", NamedTextColor.LIGHT_PURPLE));
    }

    private void grantMedicineXp(Player player, PlayerSurvivalState st, double amount) {
        int idx = PlayerSurvivalState.SKILL_MEDICINE;
        st.skillXp[idx] += amount;
        int curLvl = st.skillLevels[idx];
        double threshold = curLvl * 100.0;
        if (curLvl < 10 && st.skillXp[idx] >= threshold) {
            st.skillXp[idx] -= threshold;
            st.skillLevels[idx]++;
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.2f);
            player.sendMessage(Component.text("Навичка «Польова Медицина» зросла до рівня " + st.skillLevels[idx] + "!", NamedTextColor.GOLD));
        }
    }

    private int findLimbNeedingSuture(PlayerSurvivalState st) {
        int bestZone = -1;
        double lowestHp = 101.0;
        for (int i = 0; i < 6; i++) {
            int w = st.limbWound[i];
            if ((w == PlayerSurvivalState.WOUND_LACERATION || w == PlayerSurvivalState.WOUND_BITE)
                    && !st.limbStitched[i] && st.limbHealth[i] < lowestHp) {
                lowestHp = st.limbHealth[i];
                bestZone = i;
            }
        }
        return bestZone;
    }

    private boolean consumeCustomItem(Player player, String customId) {
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = contents[i];
            if (CustomItems.isCustomItem(stack, customId)) {
                stack.subtract(1);
                player.getInventory().setItem(i, stack.getAmount() > 0 ? stack : null);
                return true;
            }
        }
        ItemStack off = player.getInventory().getItemInOffHand();
        if (CustomItems.isCustomItem(off, customId)) {
            off.subtract(1);
            player.getInventory().setItemInOffHand(off.getAmount() > 0 ? off : null);
            return true;
        }
        return false;
    }

    private void sendDetailedDiagnosticReport(Player player, PlayerSurvivalState st) {
        player.sendMessage(Component.text("=== Анатомічний Огляд Тіла ===", NamedTextColor.GOLD, TextDecoration.BOLD));
        for (int i = 0; i < 6; i++) {
            NamedTextColor hc = st.limbHealth[i] >= 80 ? NamedTextColor.GREEN
                    : (st.limbHealth[i] >= 50 ? NamedTextColor.YELLOW : NamedTextColor.RED);
            Component line = Component.text(" • " + getLimbNameUkr(i) + ": ", NamedTextColor.GRAY)
                    .append(Component.text(String.format("%.0f%%", st.limbHealth[i]), hc))
                    .append(Component.text(" | Травма: ", NamedTextColor.DARK_GRAY))
                    .append(Component.text(getWoundNameUkr(st.limbWound[i]),
                            st.limbWound[i] == PlayerSurvivalState.WOUND_NONE ? NamedTextColor.GREEN : NamedTextColor.RED))
                    .append(Component.text(" | " + getTreatmentStatusUkr(st.limbBandaged[i], st.limbStitched[i], st.limbSplinted[i]),
                            NamedTextColor.AQUA));
            player.sendMessage(line);
        }
        player.sendMessage(Component.text("Знеболення: " + st.painkillerSeconds + "с | Кров на одязі: "
                + (int) st.bloodContamination + "% | Медицина: Рівень " + st.skillLevels[PlayerSurvivalState.SKILL_MEDICINE], NamedTextColor.YELLOW));
    }

    // =========================================================================
    // 4. COMMANDS (/health, /body, /med)
    // =========================================================================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Команда доступна лише для гравців.");
            return true;
        }

        PlayerSurvivalState st = stateManager.get(player);
        if (args.length > 0) {
            if (args[0].equalsIgnoreCase("treat") || args[0].equalsIgnoreCase("auto")) {
                treatMostSevereWound(player, st);
                return true;
            }
            if (args[0].equalsIgnoreCase("inspect") || args[0].equalsIgnoreCase("status")) {
                sendDetailedDiagnosticReport(player, st);
                return true;
            }
        }

        openAnatomyGui(player);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("gui", "treat", "inspect");
        }
        return List.of();
    }

    // =========================================================================
    // 5. HELPERS & UKRAINIAN LOCALIZATION
    // =========================================================================

    private boolean isExemptPlayer(Player player) {
        return player.isDead()
                || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR
                || player.getWorld().getName().equals(cfg.spawnWorldName);
    }

    private int mapSlotToZone(int slot) {
        return switch (slot) {
            case SLOT_HEAD -> PlayerSurvivalState.LIMB_HEAD;
            case SLOT_TORSO -> PlayerSurvivalState.LIMB_TORSO;
            case SLOT_LEFT_ARM -> PlayerSurvivalState.LIMB_LEFT_ARM;
            case SLOT_RIGHT_ARM -> PlayerSurvivalState.LIMB_RIGHT_ARM;
            case SLOT_LEFT_LEG -> PlayerSurvivalState.LIMB_LEFT_LEG;
            case SLOT_RIGHT_LEG -> PlayerSurvivalState.LIMB_RIGHT_LEG;
            default -> -1;
        };
    }

    public static String getLimbNameUkr(int zone) {
        return switch (zone) {
            case PlayerSurvivalState.LIMB_HEAD -> "Голова та Шия";
            case PlayerSurvivalState.LIMB_TORSO -> "Грудна клітка та Торс";
            case PlayerSurvivalState.LIMB_LEFT_ARM -> "Ліва рука";
            case PlayerSurvivalState.LIMB_RIGHT_ARM -> "Права рука";
            case PlayerSurvivalState.LIMB_LEFT_LEG -> "Ліва нога";
            case PlayerSurvivalState.LIMB_RIGHT_LEG -> "Права нога";
            default -> "Невідома зона";
        };
    }

    public static String getWoundNameUkr(int wound) {
        return switch (wound) {
            case PlayerSurvivalState.WOUND_NONE -> "Немає";
            case PlayerSurvivalState.WOUND_SCRATCH -> "Подряпина";
            case PlayerSurvivalState.WOUND_LACERATION -> "Глибока рвана рана";
            case PlayerSurvivalState.WOUND_FRACTURE -> "Перелом кістки";
            case PlayerSurvivalState.WOUND_BITE -> "Укус зараженого";
            case PlayerSurvivalState.WOUND_BURN -> "Опік";
            default -> "Немає";
        };
    }

    public static String getTreatmentStatusUkr(boolean bandaged, boolean stitched, boolean splinted) {
        List<String> parts = new ArrayList<>(3);
        if (bandaged) parts.add("Перев'язано");
        if (stitched) parts.add("Накладено шви");
        if (splinted) parts.add("Зафіксовано шиною");
        if (parts.isEmpty()) return "Без перев'язки";
        return String.join(", ", parts);
    }

    private String getBiomechanicalDescriptionUkr(int zone, double hp, int wound, boolean splinted) {
        return switch (zone) {
            case PlayerSurvivalState.LIMB_HEAD -> (hp < 50.0 || wound == PlayerSurvivalState.WOUND_FRACTURE)
                    ? "АКТИВНО: Контузія, періодична нудота та дзвін у вухах"
                    : "Норма: Ясна свідомість (контузія при <50%)";
            case PlayerSurvivalState.LIMB_TORSO -> (hp < 50.0)
                    ? "АКТИВНО: Важке дихання, підвищена вразливість"
                    : "Норма: Захист життєво важливих органів";
            case PlayerSurvivalState.LIMB_LEFT_ARM -> (hp < 45.0 || wound == PlayerSurvivalState.WOUND_FRACTURE)
                    ? "АКТИВНО: Ослаблений хват щита та допоміжної руки"
                    : "Норма: Стабільне утримання спорядження";
            case PlayerSurvivalState.LIMB_RIGHT_ARM -> (hp < 60.0 || wound == PlayerSurvivalState.WOUND_LACERATION || wound == PlayerSurvivalState.WOUND_FRACTURE)
                    ? "АКТИВНО: Сповільнені та слабкі удари зброєю (Mining Fatigue)"
                    : "Норма: Повна бойова швидкість ударів (штраф при <60%)";
            case PlayerSurvivalState.LIMB_LEFT_LEG, PlayerSurvivalState.LIMB_RIGHT_LEG ->
                    (hp < 60.0 || (wound == PlayerSurvivalState.WOUND_FRACTURE && !splinted))
                            ? "АКТИВНО: Виражена кульгавість та сповільнення руху (Slowness)"
                            : "Норма: Повна швидкість бігу (кульгавість при <60%)";
            default -> "Норма";
        };
    }

    private String buildProgressBar(double pct) {
        int filled = (int) Math.round(Math.max(0.0, Math.min(100.0, pct)) / 10.0);
        return "[" + "█".repeat(filled) + "░".repeat(10 - filled) + "]";
    }
}
