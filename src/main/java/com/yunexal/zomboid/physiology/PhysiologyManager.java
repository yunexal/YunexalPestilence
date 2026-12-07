package com.yunexal.zomboid.physiology;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.type.Campfire;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerStatisticIncrementEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Random;

public class PhysiologyManager extends BukkitRunnable implements Listener {

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final NoiseBus noiseBus;
    private final Random random = new Random();
    private int tickCounter = 0;

    public PhysiologyManager(Plugin plugin, ZomboidConfig cfg, StateManager stateManager, NoiseBus noiseBus) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.noiseBus = noiseBus;
    }

    public PhysiologyManager(ZomboidConfig cfg, StateManager stateManager, NoiseBus noiseBus) {
        this(null, cfg, stateManager, noiseBus);
    }

    @Override
    public void run() {
        tickCounter++;

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead()
                    || player.getGameMode() == GameMode.CREATIVE
                    || player.getGameMode() == GameMode.SPECTATOR
                    || player.getWorld().getName().equals(cfg.spawnWorldName)) {
                continue;
            }

            PlayerSurvivalState st = stateManager.get(player);

            // 1. Real-Time Equipment & Inventory Weight
            int athleticsLevel = getAthleticsLevel(st);
            st.maxWeightKg = 26.0
                    + (athleticsLevel - 1) * 1.5
                    + ("MAN_AT_ARMS".equals(st.professionId) ? 6.0 : 0.0);
            st.carryWeightKg = Math.round(computeWeightKg(player) * 10.0) / 10.0;

            double weightRatio = st.maxWeightKg > 0.0 ? (st.carryWeightKg / st.maxWeightKg) : 0.0;
            boolean overloaded = st.carryWeightKg > st.maxWeightKg;
            boolean severelyOverloaded = weightRatio > 1.25;

            if (severelyOverloaded) {
                int slowAmp = weightRatio > 1.50 ? 1 : 0;
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, slowAmp, false, false, false));
                if (tickCounter % 8 == 0) {
                    st.pushToast(Component.text(
                            String.format("Перевантаження (%.1f / %.1f кг)! Вага сковує рухи.", st.carryWeightKg, st.maxWeightKg),
                            NamedTextColor.RED), 2400L);
                }
            }

            if (overloaded && (player.isSprinting() || player.getVelocity().lengthSquared() > 0.015) && tickCounter % 3 == 0) {
                double overloadNoise = Math.min(20.0, 7.0 + (st.carryWeightKg - st.maxWeightKg) * 0.85);
                noiseBus.emitNoise(player, player.getLocation(), overloadNoise);
            }

            // 2. Fatigue & Bed / Campfire Rest System
            boolean nearLitCampfire = isNearLitCampfire(player.getLocation(), 4.0);
            boolean restingAtCampfire = nearLitCampfire && player.isSneaking() && !st.isInDangerOrCombat();
            boolean sleepingInBed = player.isSleeping();

            if (sleepingInBed || restingAtCampfire) {
                double fatigueRecovery = sleepingInBed ? 4.5 : 1.6;
                st.fatigue = Math.max(0.0, st.fatigue - fatigueRecovery);

                double maxStamina = getMaxStaminaCap(st);
                st.stamina = Math.min(maxStamina, st.stamina + (sleepingInBed ? 7.5 : 4.2));

                if (tickCounter % 3 == 0) {
                    st.pushToast(Component.text("Відпочинок: втома спадає...", NamedTextColor.GREEN), 2200L);
                }
            } else {
                double fatigueGain = 0.04;
                if (player.isSprinting()) {
                    fatigueGain += 0.045;
                }
                if (overloaded) {
                    fatigueGain += Math.min(0.10, (weightRatio - 1.0) * 0.12);
                }
                if (st.calories < 600.0) {
                    fatigueGain += 0.03;
                }
                st.fatigue = Math.min(100.0, st.fatigue + fatigueGain);

                if (st.fatigue > 75.0 && tickCounter % 18 == 0) {
                    st.pushToast(Component.text(
                            "Сил майже не лишилось (Втома " + (int) st.fatigue + "%). Відпочиньте біля багаття або в ліжку!",
                            NamedTextColor.GOLD), 2600L);
                }
                if (st.fatigue > 90.0) {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, false, false, false));
                }
            }

            // 3. Dynamic Stamina System
            double athleticsFactor = Math.max(0.45, 1.0 - (athleticsLevel - 1) * 0.065);
            double overloadPenalty = overloaded ? (1.0 + Math.min(1.5, (weightRatio - 1.0) * 1.4)) : 1.0;
            double maxStamina = getMaxStaminaCap(st);

            if (player.isSprinting() || player.isSwimming()) {
                double baseDrain = player.isSwimming() ? 1.5 : 1.85;
                double drain = baseDrain * athleticsFactor * overloadPenalty;
                st.stamina = Math.max(0.0, st.stamina - drain);
                if (st.stamina <= 2.0 && player.isSprinting()) {
                    player.setSprinting(false);
                }
            } else if (!sleepingInBed && !restingAtCampfire) {
                double recovery = player.isSneaking() ? 2.4 : 1.75;
                if (nearLitCampfire) {
                    recovery += 1.4;
                }
                if (st.calories >= 2400.0) {
                    recovery *= 1.15;
                }
                if (st.fatigue > 75.0) {
                    recovery *= 0.50;
                }
                if (overloaded) {
                    recovery *= 0.65;
                }
                st.stamina = Math.min(maxStamina, st.stamina + recovery);
            }

            if (st.stamina > maxStamina) {
                st.stamina = maxStamina;
            }

            // Low stamina panting & melee weakness (< 18%)
            if (st.stamina < 18.0) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 40, 0, false, false, false));
                if (tickCounter % 3 == 0) {
                    Location eye = player.getEyeLocation();
                    player.getWorld().spawnParticle(Particle.CLOUD, eye.add(eye.getDirection().multiply(0.35)),
                            4, 0.12, 0.08, 0.12, 0.01);
                    player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_BREATH, 0.85f, 0.85f);
                    noiseBus.emitNoise(player, player.getLocation(), 10.0);
                    st.pushToast(Component.text("Важка задишка! Удари ослаблені (-30%), дихання чути поруч.", NamedTextColor.YELLOW), 2200L);
                }
            }

            // 4. Hygiene, Zombie Blood Contamination & Passive Washing
            if (st.bloodContamination > 0.0) {
                boolean inWater = player.isInWater();
                boolean inRain = player.getWorld().hasStorm() && isExposedToSky(player.getLocation());
                if (inWater || inRain) {
                    double washRate = inWater ? 5.0 : 1.5;
                    st.bloodContamination = Math.max(0.0, st.bloodContamination - washRate);
                    if (inWater && tickCounter % 2 == 0) {
                        player.getWorld().spawnParticle(Particle.SPLASH, player.getLocation().add(0, 0.8, 0),
                                8, 0.3, 0.2, 0.3, 0.05);
                    }
                }

                // Scent trail alerting nearby zombies when bloodContamination > 50%
                if (st.bloodContamination > 50.0) {
                    if (st.bleeding && st.woundInfectionDelay > 0 && st.pendingInfectionRisk < 40) {
                        st.pendingInfectionRisk = Math.min(95, st.pendingInfectionRisk + 12);
                    }
                    if (tickCounter % 6 == 0) {
                        double scentRadius = 8.0 + ((st.bloodContamination - 50.0) / 50.0) * 4.0;
                        noiseBus.emitNoise(player, player.getLocation(), scentRadius);
                        player.getWorld().spawnParticle(
                                Particle.DUST,
                                player.getLocation().add(0, 0.9, 0),
                                4, 0.25, 0.3, 0.25,
                                new Particle.DustOptions(Color.fromRGB(130, 10, 10), 1.0f)
                        );
                        if (tickCounter % 18 == 0) {
                            st.pushToast(Component.text(
                                    "Запах трупної крові (" + (int) st.bloodContamination + "%) приваблює мерців! Змийте водою або милом.",
                                    NamedTextColor.DARK_RED), 2600L);
                        }
                    }
                }
            }

            // 5. Calorie Nutrition & Food Poisoning
            double calorieBurn = 0.35;
            if (player.isSprinting() || player.isSwimming()) {
                calorieBurn += 0.85;
            }
            if (overloaded) {
                calorieBurn += 0.30;
            }
            st.calories = Math.max(0.0, st.calories - calorieBurn);

            if (st.calories < 350.0) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 40, 0, false, false, false));
                if (tickCounter % 15 == 0) {
                    st.pushToast(Component.text(
                            "Критичний дефіцит калорій (" + (int) st.calories + " ккал)! Організм виснажений.",
                            NamedTextColor.RED), 2500L);
                }
            }

            if (st.foodPoisoningSeconds > 0) {
                st.foodPoisoningSeconds--;
                st.thirst = Math.max(0.0, st.thirst - 0.22);
                st.stamina = Math.max(0.0, st.stamina - 0.75);
                player.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 50, 1, false, false, false));
                if (st.foodPoisoningSeconds % 8 == 0) {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 100, 0, false, false, false));
                    player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 45, 0, false, false, false));
                    player.playSound(player.getLocation(), Sound.ENTITY_HUSK_HURT, 0.6f, 0.8f);
                    st.pushToast(Component.text(
                            "Харчове отруєння (" + st.foodPoisoningSeconds + "с)! Прийміть активоване вугілля.",
                            NamedTextColor.DARK_GREEN), 2400L);
                }
                if (st.foodPoisoningSeconds == 0) {
                    player.sendMessage(Component.text("Симптоми харчового отруєння відступили.", NamedTextColor.GREEN));
                }
            }
        }
    }

    public static double computeWeightKg(Player player) {
        PlayerInventory inv = player.getInventory();
        double total = 0.0;

        for (ItemStack item : inv.getStorageContents()) {
            total += getItemWeightKg(item);
        }
        for (ItemStack armor : inv.getArmorContents()) {
            total += getItemWeightKg(armor);
        }
        total += getItemWeightKg(inv.getItemInOffHand());

        return total;
    }

    public static double getItemWeightKg(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return 0.0;
        }

        int amount = Math.max(1, item.getAmount());
        String customId = CustomItems.getItemId(item);
        if (customId != null) {
            return switch (customId) {
                case "crowbar" -> 2.6 * amount;
                case "wooden_stakes" -> 0.6 * amount;
                case "boiled_water", "raw_water", "herbal_tea", "painkiller_tincture", "fermented_mash", "moonshine" -> 0.5 * amount;
                case "splint", "signal_torch", "medical_manual", "whetstone", "decoy_stone", "iron_scrap" -> 0.3 * amount;
                case "smoked_meat", "soap_bar" -> 0.2 * amount;
                default -> 0.1 * amount;
            };
        }

        Material type = item.getType();
        String name = type.name();

        // Armor pieces
        if (name.startsWith("NETHERITE_") || name.startsWith("IRON_") || name.startsWith("DIAMOND_") || name.startsWith("GOLDEN_")) {
            if (name.endsWith("_CHESTPLATE")) return (name.startsWith("DIAMOND_") ? 4.8 : 5.5) * amount;
            if (name.endsWith("_LEGGINGS")) return (name.startsWith("DIAMOND_") ? 4.2 : 4.6) * amount;
            if (name.endsWith("_HELMET")) return (name.startsWith("DIAMOND_") ? 3.2 : 3.6) * amount;
            if (name.endsWith("_BOOTS")) return 3.2 * amount;
        }
        if (name.startsWith("CHAINMAIL_")) {
            if (name.endsWith("_CHESTPLATE") || name.endsWith("_LEGGINGS")
                    || name.endsWith("_HELMET") || name.endsWith("_BOOTS")) {
                return 2.2 * amount;
            }
        }
        if (name.startsWith("LEATHER_")) {
            if (name.endsWith("_CHESTPLATE") || name.endsWith("_LEGGINGS")
                    || name.endsWith("_HELMET") || name.endsWith("_BOOTS")) {
                return 0.9 * amount;
            }
        }
        if (type == Material.SHIELD) {
            return 2.8 * amount;
        }

        // Heavy weapons & tools (Axes, Maces, Pickaxes, Shovels, Hoes)
        if (type == Material.MACE) {
            return 2.8 * amount;
        }
        if (name.endsWith("_AXE")) {
            return 2.4 * amount;
        }
        if (name.endsWith("_PICKAXE")) {
            return 2.2 * amount;
        }
        if (name.endsWith("_SHOVEL") || name.endsWith("_HOE")) {
            return 2.0 * amount;
        }

        // Swords, Bows, Crossbows, Tridents
        if (name.endsWith("_SWORD") || type == Material.BOW || type == Material.CROSSBOW || type == Material.TRIDENT) {
            return 1.4 * amount;
        }

        // Potions, Bottles & Stews
        if (type == Material.POTION || type == Material.SPLASH_POTION || type == Material.LINGERING_POTION
                || type == Material.HONEY_BOTTLE || type == Material.GLASS_BOTTLE
                || type == Material.MUSHROOM_STEW || type == Material.RABBIT_STEW || type == Material.SUSPICIOUS_STEW
                || type == Material.MILK_BUCKET || type == Material.WATER_BUCKET || type == Material.LAVA_BUCKET) {
            return (name.endsWith("_BUCKET") ? 1.8 : 0.5) * amount;
        }

        // Logs, Stone, Planks, Ores, Bricks & Building Blocks (0.08 kg per item in stack)
        if (name.endsWith("_LOG") || name.endsWith("_WOOD") || name.endsWith("_PLANKS")
                || name.contains("STONE") || name.contains("COBBLESTONE") || name.contains("DEEPSLATE")
                || name.endsWith("_ORE") || name.endsWith("_BRICKS") || name.endsWith("_BLOCK")
                || type == Material.DIRT || type == Material.GRAVEL || type == Material.SAND) {
            return 0.08 * amount;
        }

        if (type.isBlock()) {
            return 0.06 * amount;
        }

        return 0.04 * amount;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerJump(PlayerStatisticIncrementEvent event) {
        if (event.getStatistic() != Statistic.JUMP) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
                || player.getWorld().getName().equals(cfg.spawnWorldName)) {
            return;
        }

        PlayerSurvivalState st = stateManager.get(player);
        int athleticsLevel = getAthleticsLevel(st);
        double athleticsFactor = Math.max(0.45, 1.0 - (athleticsLevel - 1) * 0.065);
        double overloadMult = st.carryWeightKg > st.maxWeightKg ? 1.4 : 1.0;

        st.stamina = Math.max(0.0, st.stamina - (1.4 * athleticsFactor * overloadMult));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombatPhysiology(EntityDamageByEntityEvent event) {
        // Case A: Player swinging melee weapon
        if (event.getDamager() instanceof Player player) {
            if (player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR
                    && !player.getWorld().getName().equals(cfg.spawnWorldName)) {

                PlayerSurvivalState st = stateManager.get(player);

                // Low stamina penalty: -30% melee damage when stamina < 18.0
                if (st.stamina < 18.0) {
                    event.setDamage(event.getDamage() * 0.70);
                }

                // Stamina drain per swing scaled by weapon weight and SKILL_ATHLETICS
                ItemStack weapon = player.getInventory().getItemInMainHand();
                double weaponWeight = getItemWeightKg(weapon);
                double baseSwingDrain = weaponWeight >= 2.0 ? 2.6 : 1.6;
                int athleticsLevel = getAthleticsLevel(st);
                double athleticsFactor = Math.max(0.45, 1.0 - (athleticsLevel - 1) * 0.065);

                st.stamina = Math.max(0.0, st.stamina - (baseSwingDrain * athleticsFactor));
                st.fatigue = Math.min(100.0, st.fatigue + 0.08);

                // Zombie blood splatter at close range (<= 3.5 blocks)
                if (event.getEntity() instanceof Zombie zombie) {
                    double dist = player.getLocation().distance(zombie.getLocation());
                    if (dist <= 3.5) {
                        boolean killingBlow = (zombie.getHealth() - event.getFinalDamage()) <= 0.0;
                        double splatter = killingBlow ? (12.0 + random.nextInt(7)) : (8.0 + random.nextInt(7));
                        st.bloodContamination = Math.min(100.0, st.bloodContamination + splatter);

                        zombie.getWorld().spawnParticle(
                                Particle.DUST,
                                zombie.getLocation().add(0, 1.0, 0),
                                killingBlow ? 12 : 6, 0.25, 0.3, 0.25,
                                new Particle.DustOptions(Color.fromRGB(150, 0, 0), 1.2f)
                        );
                    }
                }
            }
        }

        // Case B: Monster hits Player while Player has high bloodContamination (> 50%)
        if (event.getEntity() instanceof Player victim && event.getDamager() instanceof Monster) {
            PlayerSurvivalState st = stateManager.get(victim);
            if (st.bloodContamination > 50.0) {
                int extraRisk = 12 + (int) ((st.bloodContamination - 50.0) * 0.30);
                st.pendingInfectionRisk = Math.min(95, Math.max(st.pendingInfectionRisk, 15) + extraRisk);
                if (st.woundInfectionDelay <= 0) {
                    st.woundInfectionDelay = 25;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBedEnter(PlayerBedEnterEvent event) {
        if (event.getBedEnterResult() != PlayerBedEnterEvent.BedEnterResult.OK) {
            return;
        }
        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);
        st.fatigue = Math.max(0.0, st.fatigue - 15.0);
        st.stamina = Math.min(getMaxStaminaCap(st), st.stamina + 20.0);
        st.pushToast(Component.text("Відпочинок: втома спадає...", NamedTextColor.GREEN), 3000L);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractHygieneAndCharcoal(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);
        ItemStack item = event.getItem();

        // 1. Purified Charcoal cures food poisoning & removes NAUSEA / POISON / HUNGER
        if (CustomItems.isCustomItem(item, "purified_charcoal")) {
            event.setCancelled(true);
            item.subtract(1);
            st.foodPoisoningSeconds = 0;
            player.removePotionEffect(PotionEffectType.NAUSEA);
            player.removePotionEffect(PotionEffectType.POISON);
            player.removePotionEffect(PotionEffectType.HUNGER);
            player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_EAT, 1.0f, 0.9f);
            player.sendMessage(Component.text("Активоване вугілля вивело токсини та зняло харчове отруєння.", NamedTextColor.GREEN));
            st.pushToast(Component.text("Отруєння нейтралізовано (Активоване вугілля)", NamedTextColor.GREEN), 2500L);
            return;
        }

        // 2. Washing blood with soap_bar or empty hand at WATER_CAULDRON / water source
        boolean holdingSoap = CustomItems.isCustomItem(item, "soap_bar");
        boolean emptyHand = (item == null || item.getType().isAir());
        if (!holdingSoap && !emptyHand) {
            return;
        }

        Block waterBlock = findTargetWaterOrCauldron(player, event.getClickedBlock());
        boolean inWater = player.isInWater();
        if (waterBlock == null && !inWater) {
            if (holdingSoap) {
                event.setCancelled(true);
                st.pushToast(Component.text("Підійдіть до води або казана з водою, щоб змити бруд милом.", NamedTextColor.YELLOW), 2400L);
            }
            return;
        }

        if (st.bloodContamination <= 0.5) {
            if (holdingSoap) {
                event.setCancelled(true);
                st.pushToast(Component.text("Ваш одяг та руки вже чисті.", NamedTextColor.GRAY), 2000L);
            }
            return;
        }

        if (holdingSoap) {
            event.setCancelled(true);
            item.subtract(1);
            st.bloodContamination = 0.0;
            consumeCauldronLevelIfApplicable(waterBlock);
            spawnWashEffects(player, 20);
            player.sendMessage(Component.text("Ви ретельно відмили всю заражену кров лужним милом!", NamedTextColor.AQUA));
            st.pushToast(Component.text("Гігієна 100%: Заражену кров повністю змито!", NamedTextColor.AQUA), 2600L);
            return;
        }

        // Empty-hand washing when clicking water cauldron or water source while sneaking or directly clicking cauldron
        if (waterBlock != null && (waterBlock.getType() == Material.WATER_CAULDRON || player.isSneaking())) {
            event.setCancelled(true);
            st.bloodContamination = Math.max(0.0, st.bloodContamination - 35.0);
            consumeCauldronLevelIfApplicable(waterBlock);
            spawnWashEffects(player, 10);
            if (st.bloodContamination <= 0.0) {
                st.pushToast(Component.text("Ви змили залишки крові водою.", NamedTextColor.AQUA), 2200L);
            } else {
                st.pushToast(Component.text(
                        "Ви змили частину крові (Залишилось: " + (int) st.bloodContamination + "%).",
                        NamedTextColor.AQUA), 2200L);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsumeNutrition(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);
        ItemStack item = event.getItem();

        if (CustomItems.isCustomItem(item, "smoked_meat")) {
            st.calories = Math.min(3200.0, st.calories + 650.0);
            st.stamina = Math.min(getMaxStaminaCap(st), st.stamina + 25.0);
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_BURP, 0.8f, 1.0f);
            st.pushToast(Component.text("+650 ккал | +25% Витривалості (Копчена солонина)", NamedTextColor.GOLD), 2800L);
            return;
        }

        Material type = item.getType();
        switch (type) {
            case ROTTEN_FLESH, BEEF, PORKCHOP, CHICKEN, MUTTON, RABBIT, COD, SALMON -> {
                st.calories = Math.min(3200.0, st.calories + 120.0);
                if (!"APOTHECARY".equals(st.professionId)) {
                    int poisonChance = (type == Material.ROTTEN_FLESH || type == Material.CHICKEN) ? 85 : 65;
                    if (random.nextInt(100) < poisonChance) {
                        st.foodPoisoningSeconds = 90;
                        player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 120, 0, false, false, false));
                        player.sendMessage(Component.text(
                                "Сире або зіпсоване м'ясо викликало гостре харчове отруєння! Прийміть активоване вугілля.",
                                NamedTextColor.DARK_GREEN));
                        st.pushToast(Component.text("Харчове отруєння (90с)!", NamedTextColor.RED), 3000L);
                    }
                } else {
                    st.pushToast(Component.text("Імунітет Аптекаря захистив вас від трупних токсинів.", NamedTextColor.GREEN), 2400L);
                }
            }
            case COOKED_BEEF, COOKED_PORKCHOP, GOLDEN_CARROT, RABBIT_STEW -> {
                st.calories = Math.min(3200.0, st.calories + 420.0);
                st.stamina = Math.min(getMaxStaminaCap(st), st.stamina + 8.0);
            }
            case COOKED_MUTTON, COOKED_SALMON, COOKED_CHICKEN, MUSHROOM_STEW, BREAD, BAKED_POTATO, PUMPKIN_PIE -> {
                st.calories = Math.min(3200.0, st.calories + 280.0);
                st.stamina = Math.min(getMaxStaminaCap(st), st.stamina + 5.0);
            }
            case COOKED_COD, COOKED_RABBIT, APPLE, CARROT, MELON_SLICE, SWEET_BERRIES, GLOW_BERRIES, DRIED_KELP -> {
                st.calories = Math.min(3200.0, st.calories + 140.0);
            }
            default -> {
                if (type.isEdible()) {
                    st.calories = Math.min(3200.0, st.calories + 150.0);
                }
            }
        }
    }

    private static int getAthleticsLevel(PlayerSurvivalState st) {
        if (st.skillLevels == null || st.skillLevels.length <= PlayerSurvivalState.SKILL_ATHLETICS) {
            return 1;
        }
        return Math.max(1, st.skillLevels[PlayerSurvivalState.SKILL_ATHLETICS]);
    }

    private static double getMaxStaminaCap(PlayerSurvivalState st) {
        return Math.max(15.0, 100.0 - st.fatigue * 0.45);
    }

    private static Block findTargetWaterOrCauldron(Player player, Block clicked) {
        if (clicked != null && (clicked.getType() == Material.WATER_CAULDRON || clicked.getType() == Material.WATER)) {
            return clicked;
        }
        Block target = player.getTargetBlockExact(4, FluidCollisionMode.SOURCE_ONLY);
        if (target != null && (target.getType() == Material.WATER || target.getType() == Material.WATER_CAULDRON)) {
            return target;
        }
        return null;
    }

    private static void consumeCauldronLevelIfApplicable(Block block) {
        if (block == null || block.getType() != Material.WATER_CAULDRON) return;
        if (block.getBlockData() instanceof Levelled levelled) {
            int nextLevel = levelled.getLevel() - 1;
            if (nextLevel <= 0) {
                block.setType(Material.CAULDRON);
            } else {
                levelled.setLevel(nextLevel);
                block.setBlockData(levelled);
            }
        }
    }

    private static void spawnWashEffects(Player player, int count) {
        Location loc = player.getLocation().add(0, 1.0, 0);
        player.getWorld().spawnParticle(Particle.SPLASH, loc, count, 0.35, 0.35, 0.35, 0.08);
        player.getWorld().spawnParticle(Particle.CLOUD, loc, Math.max(3, count / 4), 0.25, 0.25, 0.25, 0.01);
        player.playSound(loc, Sound.ENTITY_GENERIC_SPLASH, 0.8f, 1.15f);
    }

    private static boolean isNearLitCampfire(Location loc, double radius) {
        int r = (int) Math.ceil(radius);
        Block center = loc.getBlock();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    Block b = center.getRelative(dx, dy, dz);
                    if ((b.getType() == Material.CAMPFIRE || b.getType() == Material.SOUL_CAMPFIRE)
                            && b.getBlockData() instanceof Campfire cf && cf.isLit()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isExposedToSky(Location loc) {
        if (loc.getWorld() == null) return false;
        int highestY = loc.getWorld().getHighestBlockYAt(loc);
        return loc.getBlockY() >= highestY;
    }
}
