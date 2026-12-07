package com.yunexal.zomboid.zombies;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.blocks.BarricadeManager;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ZombieDirector extends BukkitRunnable implements Listener {

    private static final Set<EntityType> BLOCKED_MONSTERS = EnumSet.of(
            EntityType.CREEPER, EntityType.SKELETON, EntityType.STRAY, EntityType.BOGGED,
            EntityType.SPIDER, EntityType.CAVE_SPIDER, EntityType.ENDERMAN, EntityType.WITCH,
            EntityType.PHANTOM, EntityType.SLIME, EntityType.BREEZE
    );

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final NoiseBus noiseBus;
    private final BarricadeManager barricadeManager;
    private final NamespacedKey archetypeKey;
    private final NamespacedKey corpseTagKey;
    private final NamespacedKey projectileTypeKey;

    private final Map<UUID, Long> screamCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> stakeCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lungeCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> spitCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> chantCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> bashBonusCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> swarmGrabCooldowns = new ConcurrentHashMap<>();
    private final Set<UUID> summonedRetainers = ConcurrentHashMap.newKeySet();

    private final Random random = new Random();
    private volatile boolean bloodMoonActive = false;

    public ZombieDirector(Plugin plugin, ZomboidConfig cfg, StateManager stateManager,
                          NoiseBus noiseBus, BarricadeManager barricadeManager) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.noiseBus = noiseBus;
        this.barricadeManager = barricadeManager;
        this.archetypeKey = new NamespacedKey(plugin, "zomboid_archetype");
        this.corpseTagKey = new NamespacedKey(plugin, "zomboid_corpse_owner");
        this.projectileTypeKey = new NamespacedKey(plugin, "zomboid_undead_projectile");
    }

    public void setBloodMoonActive(boolean active) {
        this.bloodMoonActive = active;
    }

    public boolean isBloodMoonActive() {
        return bloodMoonActive;
    }

    public boolean isInSafeOutpost(Location loc) {
        if (loc == null || loc.getWorld() == null || !loc.getWorld().getName().equals(cfg.worldName)) return false;
        double dx = loc.getX() - cfg.borderCenterX;
        double dz = loc.getZ() - cfg.borderCenterZ;
        return (dx * dx + dz * dz) <= (cfg.safeOutpostRadius * cfg.safeOutpostRadius);
    }

    public Zombie spawnArchetype(Location loc, ZombieArchetype type) {
        EntityType et = (type == ZombieArchetype.SHAMBLER
                || type == ZombieArchetype.BLOATER
                || type == ZombieArchetype.EXECUTIONER
                || type == ZombieArchetype.FALLEN_KING)
                ? EntityType.HUSK : EntityType.ZOMBIE;
        Zombie z = (Zombie) loc.getWorld().spawnEntity(loc, et, CreatureSpawnEvent.SpawnReason.CUSTOM);
        applyArchetype(z, type);
        return z;
    }

    public void applyArchetype(Zombie z, ZombieArchetype type) {
        z.getPersistentDataContainer().set(archetypeKey, PersistentDataType.STRING, type.name());
        z.setAdult();
        z.setCanPickupItems(false);
        if (cfg.zombieSunburnDisabled) {
            z.setShouldBurnInDay(false);
        }

        if (z.getAttribute(Attribute.MAX_HEALTH) != null) {
            z.getAttribute(Attribute.MAX_HEALTH).setBaseValue(type.maxHealth);
            z.setHealth(type.maxHealth);
        }
        if (z.getAttribute(Attribute.MOVEMENT_SPEED) != null) {
            z.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(type.moveSpeed);
        }
        if (z.getAttribute(Attribute.KNOCKBACK_RESISTANCE) != null) {
            z.getAttribute(Attribute.KNOCKBACK_RESISTANCE).setBaseValue(type.knockbackResistance);
        }
        if (z.getAttribute(Attribute.ATTACK_DAMAGE) != null) {
            z.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(type.attackDamage);
        }
        if (z.getAttribute(Attribute.FOLLOW_RANGE) != null) {
            double sight = cfg.normalSightRange;
            if (type == ZombieArchetype.STALKER) {
                sight *= 1.45;
            } else if (type.elite) {
                sight *= 1.25;
            }
            z.getAttribute(Attribute.FOLLOW_RANGE).setBaseValue(sight);
        }
        if (z.getAttribute(Attribute.SCALE) != null) {
            double scale = switch (type) {
                case CRAWLER -> 0.62;
                case BLOATER -> 1.12;
                case EXECUTIONER -> 1.18;
                case FALLEN_KING -> 1.22;
                default -> 1.0;
            };
            z.getAttribute(Attribute.SCALE).setBaseValue(scale);
        }

        updateNameplate(z, type, type.elite);

        EntityEquipment eq = z.getEquipment();
        if (eq == null) return;
        eq.clear();
        equipArchetype(eq, type);
    }

    private void updateNameplate(Zombie z, ZombieArchetype type, boolean visible) {
        if (type == null) return;
        double hp = Math.max(0.0, z.getHealth());
        boolean damaged = hp < type.maxHealth - 0.5;
        Component name;
        if (type.elite) {
            name = Component.text("☠ " + type.displayName + " ", type.nameColor, TextDecoration.BOLD)
                    .append(Component.text(String.format("[%.0f❤]", Math.ceil(hp / 2.0)), NamedTextColor.RED)
                            .decoration(TextDecoration.BOLD, false));
        } else if (damaged) {
            name = Component.text(type.displayName + " ", type.nameColor)
                    .append(Component.text(String.format("[%.0f❤]", Math.ceil(hp / 2.0)), NamedTextColor.RED));
        } else {
            name = Component.text(type.displayName, type.nameColor);
        }
        z.customName(name);
        z.setCustomNameVisible(visible || type.elite || damaged);
    }

    private void equipArchetype(EntityEquipment eq, ZombieArchetype type) {
        eq.setHelmetDropChance(0.0f);
        eq.setChestplateDropChance(0.0f);
        eq.setLeggingsDropChance(0.0f);
        eq.setBootsDropChance(0.0f);
        eq.setItemInMainHandDropChance(0.0f);
        eq.setItemInOffHandDropChance(0.0f);

        switch (type) {
            case SHAMBLER -> {
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setBoots(tintedLeather(Material.LEATHER_BOOTS, type.leatherColor));
                eq.setChestplateDropChance(0.04f);
                eq.setBootsDropChance(0.04f);
            }
            case RUNNER -> {
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setLeggings(tintedLeather(Material.LEATHER_LEGGINGS, type.leatherColor));
                eq.setItemInOffHand(new ItemStack(Material.BONE));
                eq.setChestplateDropChance(0.04f);
            }
            case BLOATER -> {
                eq.setHelmet(tintedLeather(Material.LEATHER_HELMET, type.leatherColor));
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setLeggings(tintedLeather(Material.LEATHER_LEGGINGS, type.leatherColor));
                eq.setBoots(tintedLeather(Material.LEATHER_BOOTS, type.leatherColor));
                eq.setItemInOffHand(new ItemStack(Material.SLIME_BALL));
            }
            case ARMORED -> {
                eq.setHelmet(new ItemStack(random.nextBoolean() ? Material.IRON_HELMET : Material.CHAINMAIL_HELMET));
                eq.setChestplate(new ItemStack(random.nextBoolean() ? Material.IRON_CHESTPLATE : Material.CHAINMAIL_CHESTPLATE));
                eq.setLeggings(new ItemStack(Material.CHAINMAIL_LEGGINGS));
                eq.setBoots(new ItemStack(Material.IRON_BOOTS));
                eq.setItemInMainHand(new ItemStack(random.nextBoolean() ? Material.IRON_AXE : Material.IRON_SWORD));
                eq.setHelmetDropChance(0.10f);
                eq.setChestplateDropChance(0.08f);
                eq.setLeggingsDropChance(0.08f);
                eq.setItemInMainHandDropChance(0.08f);
            }
            case SCREAMER -> {
                eq.setHelmet(tintedLeather(Material.LEATHER_HELMET, type.leatherColor));
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setBoots(tintedLeather(Material.LEATHER_BOOTS, type.leatherColor));
                eq.setItemInMainHand(new ItemStack(Material.SOUL_LANTERN));
                eq.setItemInOffHand(new ItemStack(Material.BELL));
                eq.setItemInOffHandDropChance(0.03f);
            }
            case CRAWLER -> {
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setItemInMainHand(new ItemStack(Material.BONE));
            }
            case PLAGUE_DOCTOR -> {
                eq.setHelmet(new ItemStack(Material.WITHER_SKELETON_SKULL));
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setLeggings(tintedLeather(Material.LEATHER_LEGGINGS, type.leatherColor));
                eq.setBoots(tintedLeather(Material.LEATHER_BOOTS, type.leatherColor));
                eq.setItemInMainHand(new ItemStack(Material.SHEARS));
                eq.setItemInOffHand(new ItemStack(Material.LANTERN));
            }
            case INQUISITOR -> {
                eq.setHelmet(tintedLeather(Material.LEATHER_HELMET, type.leatherColor));
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setLeggings(tintedLeather(Material.LEATHER_LEGGINGS, type.leatherColor));
                eq.setBoots(new ItemStack(Material.CHAINMAIL_BOOTS));
                eq.setItemInMainHand(new ItemStack(Material.IRON_SWORD));
                eq.setItemInOffHand(new ItemStack(Material.TORCH));
                eq.setItemInMainHandDropChance(0.06f);
            }
            case BUTCHER -> {
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setLeggings(tintedLeather(Material.LEATHER_LEGGINGS, Color.fromRGB(45, 35, 30)));
                eq.setBoots(tintedLeather(Material.LEATHER_BOOTS, type.leatherColor));
                eq.setItemInMainHand(new ItemStack(Material.IRON_AXE));
                eq.setItemInOffHand(new ItemStack(Material.BEEF));
                eq.setItemInMainHandDropChance(0.10f);
            }
            case MINER -> {
                eq.setHelmet(new ItemStack(Material.GOLDEN_HELMET));
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setLeggings(tintedLeather(Material.LEATHER_LEGGINGS, type.leatherColor));
                eq.setBoots(new ItemStack(Material.IRON_BOOTS));
                eq.setItemInMainHand(new ItemStack(Material.IRON_PICKAXE));
                eq.setItemInOffHand(new ItemStack(Material.TORCH));
                eq.setItemInMainHandDropChance(0.10f);
            }
            case STALKER -> {
                eq.setHelmet(new ItemStack(Material.WITHER_SKELETON_SKULL));
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setLeggings(tintedLeather(Material.LEATHER_LEGGINGS, type.leatherColor));
                eq.setBoots(tintedLeather(Material.LEATHER_BOOTS, type.leatherColor));
                eq.setItemInMainHand(new ItemStack(Material.IRON_SWORD));
            }
            case ROYAL_GUARD -> {
                eq.setHelmet(new ItemStack(Material.IRON_HELMET));
                eq.setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
                eq.setLeggings(new ItemStack(Material.CHAINMAIL_LEGGINGS));
                eq.setBoots(new ItemStack(Material.IRON_BOOTS));
                eq.setItemInMainHand(new ItemStack(Material.IRON_SWORD));
                eq.setItemInOffHand(new ItemStack(Material.SHIELD));
                eq.setHelmetDropChance(0.12f);
                eq.setChestplateDropChance(0.10f);
                eq.setItemInMainHandDropChance(0.12f);
                eq.setItemInOffHandDropChance(0.10f);
            }
            case SPITTER -> {
                eq.setHelmet(tintedLeather(Material.LEATHER_HELMET, type.leatherColor));
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setBoots(tintedLeather(Material.LEATHER_BOOTS, type.leatherColor));
                eq.setItemInMainHand(new ItemStack(Material.SLIME_BALL));
                eq.setItemInOffHand(new ItemStack(Material.FERMENTED_SPIDER_EYE));
            }
            case NECRO_PRIEST -> {
                eq.setHelmet(new ItemStack(Material.GOLDEN_HELMET));
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setLeggings(tintedLeather(Material.LEATHER_LEGGINGS, type.leatherColor));
                eq.setBoots(tintedLeather(Material.LEATHER_BOOTS, type.leatherColor));
                eq.setItemInMainHand(new ItemStack(Material.GOLDEN_HOE));
                eq.setItemInOffHand(new ItemStack(Material.BOOK));
            }
            case EXECUTIONER -> {
                eq.setHelmet(new ItemStack(Material.NETHERITE_HELMET));
                eq.setChestplate(tintedLeather(Material.LEATHER_CHESTPLATE, type.leatherColor));
                eq.setLeggings(new ItemStack(Material.IRON_LEGGINGS));
                eq.setBoots(new ItemStack(Material.NETHERITE_BOOTS));
                eq.setItemInMainHand(new ItemStack(Material.NETHERITE_AXE));
                eq.setItemInMainHandDropChance(0.08f);
            }
            case FALLEN_KING -> {
                eq.setHelmet(new ItemStack(Material.GOLDEN_HELMET));
                eq.setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
                eq.setLeggings(new ItemStack(Material.NETHERITE_LEGGINGS));
                eq.setBoots(new ItemStack(Material.GOLDEN_BOOTS));
                eq.setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
                eq.setItemInOffHand(new ItemStack(Material.SHIELD));
                eq.setHelmetDropChance(0.25f);
                eq.setItemInMainHandDropChance(0.15f);
            }
        }
    }

    private ItemStack tintedLeather(Material mat, Color color) {
        ItemStack stack = new ItemStack(mat);
        if (color != null && stack.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(color);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public ZombieArchetype getArchetype(Entity entity) {
        String raw = entity.getPersistentDataContainer().get(archetypeKey, PersistentDataType.STRING);
        if (raw == null) return null;
        try {
            return ZombieArchetype.valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        Location loc = event.getLocation();
        if (event.getEntity() instanceof Zombie && isInSafeOutpost(loc)
                && event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM) {
            event.setCancelled(true);
            return;
        }

        if (cfg.blockNonThematicMobs && BLOCKED_MONSTERS.contains(event.getEntityType())) {
            event.setCancelled(true);
            return;
        }

        if (event.getEntity() instanceof Zombie z && event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM) {
            if (z.getPersistentDataContainer().has(corpseTagKey, PersistentDataType.STRING)) return;
            if (getArchetype(z) != null) return;

            ZombieArchetype rolled = rollNaturalArchetype(z.getWorld(), loc);
            applyArchetype(z, rolled);
        }
    }

    public ZombieArchetype rollNaturalArchetype(World world, Location loc) {
        int roll = random.nextInt(100);
        boolean night = world.getTime() >= 13000L && world.getTime() <= 23000L;

        if (loc != null) {
            double dx = loc.getX() - cfg.borderCenterX;
            double dz = loc.getZ() - cfg.borderCenterZ;
            double dist = Math.hypot(dx, dz);

            // 1. Royal Capital Vallengard & Outer Ring (dist <= 165)
            if (dist <= 165.0) {
                if (dist <= 75.0 && roll < 2) return ZombieArchetype.FALLEN_KING;
                if (roll < 7) return ZombieArchetype.EXECUTIONER;
                if (roll < 23) return ZombieArchetype.ROYAL_GUARD;
                if (roll < 36) return ZombieArchetype.PLAGUE_DOCTOR;
                if (roll < 48) return ZombieArchetype.BUTCHER;
                if (roll < 62) return ZombieArchetype.ARMORED;
                if (roll < 70) return ZombieArchetype.INQUISITOR;
                if (roll < 76) return ZombieArchetype.NECRO_PRIEST;
                if (night || bloodMoonActive) {
                    if (roll < 84) return ZombieArchetype.STALKER;
                    if (roll < 91) return ZombieArchetype.SCREAMER;
                    if (roll < 96) return ZombieArchetype.SPITTER;
                }
                return ZombieArchetype.SHAMBLER;
            }

            // 2. Western Royal Mines Quadrant (dx < -|dz|)
            if (dx < -Math.abs(dz) && dist <= 1350.0) {
                if (roll < 30) return ZombieArchetype.MINER;
                if (roll < 46) return ZombieArchetype.ARMORED;
                if (roll < 55) return ZombieArchetype.BLOATER;
                if (roll < 62) return ZombieArchetype.CRAWLER;
                if (roll < 69) return ZombieArchetype.SPITTER;
                if (night || bloodMoonActive) {
                    if (roll < 78) return ZombieArchetype.STALKER;
                    if (roll < 88) return ZombieArchetype.RUNNER;
                    if (roll < 94) return ZombieArchetype.SCREAMER;
                }
                return ZombieArchetype.SHAMBLER;
            }
        }

        // 3. Blood Moon Global Table
        if (bloodMoonActive) {
            if (roll < 20) return ZombieArchetype.RUNNER;
            if (roll < 32) return ZombieArchetype.STALKER;
            if (roll < 42) return ZombieArchetype.SPITTER;
            if (roll < 51) return ZombieArchetype.SCREAMER;
            if (roll < 60) return ZombieArchetype.INQUISITOR;
            if (roll < 70) return ZombieArchetype.BLOATER;
            if (roll < 78) return ZombieArchetype.ARMORED;
            if (roll < 84) return ZombieArchetype.BUTCHER;
            if (roll < 89) return ZombieArchetype.NECRO_PRIEST;
            if (roll < 92) return ZombieArchetype.EXECUTIONER;
            if (roll < 96) return ZombieArchetype.CRAWLER;
            return ZombieArchetype.SHAMBLER;
        }

        // 4. Nighttime Global Table
        if (night) {
            if (roll < 16) return ZombieArchetype.RUNNER;
            if (roll < 26) return ZombieArchetype.STALKER;
            if (roll < 34) return ZombieArchetype.SPITTER;
            if (roll < 41) return ZombieArchetype.SCREAMER;
            if (roll < 48) return ZombieArchetype.INQUISITOR;
            if (roll < 56) return ZombieArchetype.BLOATER;
            if (roll < 64) return ZombieArchetype.ARMORED;
            if (roll < 70) return ZombieArchetype.PLAGUE_DOCTOR;
            if (roll < 75) return ZombieArchetype.BUTCHER;
            if (roll < 79) return ZombieArchetype.MINER;
            if (roll < 83) return ZombieArchetype.NECRO_PRIEST;
            if (roll < 87) return ZombieArchetype.CRAWLER;
            return ZombieArchetype.SHAMBLER;
        }

        // 5. Daytime Global Table
        if (roll < 8) return ZombieArchetype.BLOATER;
        if (roll < 16) return ZombieArchetype.ARMORED;
        if (roll < 21) return ZombieArchetype.SCREAMER;
        if (roll < 26) return ZombieArchetype.CRAWLER;
        if (roll < 32) return ZombieArchetype.PLAGUE_DOCTOR;
        if (roll < 38) return ZombieArchetype.BUTCHER;
        if (roll < 44) return ZombieArchetype.MINER;
        if (roll < 49) return ZombieArchetype.SPITTER;
        if (roll < 53) return ZombieArchetype.INQUISITOR;
        if (roll < 56) return ZombieArchetype.ROYAL_GUARD;
        if (roll < 62) return ZombieArchetype.RUNNER;
        return ZombieArchetype.SHAMBLER;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTargetStealthAndScreamer(EntityTargetLivingEntityEvent event) {
        if (!(event.getEntity() instanceof Zombie zombie)) return;
        if (!(event.getTarget() instanceof Player player)) return;

        ZombieArchetype type = getArchetype(zombie);

        // Stealth check: sneaking in dark with low noise and no torch reduces sight range
        if (event.getReason() == EntityTargetLivingEntityEvent.TargetReason.CLOSEST_PLAYER) {
            PlayerSurvivalState st = stateManager.get(player);
            double dist = zombie.getLocation().distance(player.getLocation());
            boolean hasBrightHand = isTorchOrLantern(player.getInventory().getItemInMainHand())
                    || isTorchOrLantern(player.getInventory().getItemInOffHand());
            int light = player.getLocation().getBlock().getLightLevel();

            // Stalkers can smell active bleeding or heavy blood contamination even in stealth
            boolean bloodScented = type == ZombieArchetype.STALKER && (st.bleeding || st.bloodContamination >= 35.0);

            if (!bloodScented && player.isSneaking() && !hasBrightHand
                    && light <= cfg.stealthLightThreshold && st.getActiveNoiseRadius() < 12.0) {
                if (dist > cfg.stealthSneakMaxSight) {
                    event.setCancelled(true);
                    return;
                }
            }

            // Behind zombie check
            Vector toPlayer = player.getLocation().toVector().subtract(zombie.getLocation().toVector()).normalize();
            Vector facing = zombie.getLocation().getDirection().normalize();
            if (!bloodScented && facing.dot(toPlayer) < -0.25 && dist > 5.0 && st.getActiveNoiseRadius() < 10.0) {
                event.setCancelled(true);
                return;
            }
        }

        // Screamer shriek when spotting a player
        if (type == ZombieArchetype.SCREAMER) {
            triggerScreamerShriek(zombie, player);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombatInteractions(EntityDamageByEntityEvent event) {
        // 1. Player or Projectile hitting a Zombie
        if (event.getEntity() instanceof Zombie z) {
            ZombieArchetype type = getArchetype(z);
            if (type == null) return;

            Player attackerPlayer = null;
            if (event.getDamager() instanceof Player p) {
                attackerPlayer = p;
            } else if (event.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player p) {
                attackerPlayer = p;
            }

            // Royal Guard & Fallen King frontal shield block (60% damage reduction unless staggered with SLOWNESS or hit from behind)
            if (type == ZombieArchetype.ROYAL_GUARD || type == ZombieArchetype.FALLEN_KING) {
                boolean staggered = z.hasPotionEffect(PotionEffectType.SLOWNESS);
                if (!staggered) {
                    Location damagerLoc = attackerPlayer != null ? attackerPlayer.getLocation() : event.getDamager().getLocation();
                    Vector toAttacker = damagerLoc.toVector().subtract(z.getLocation().toVector()).setY(0);
                    Vector guardFacing = z.getLocation().getDirection().setY(0);
                    if (toAttacker.lengthSquared() > 0.0001 && guardFacing.lengthSquared() > 0.0001) {
                        double dot = guardFacing.normalize().dot(toAttacker.normalize());
                        if (dot >= -0.15) {
                            event.setDamage(event.getDamage() * 0.40);
                            Location blockLoc = z.getLocation().add(0, 1.1, 0);
                            z.getWorld().playSound(blockLoc, Sound.ITEM_SHIELD_BLOCK, 1.2f, 0.9f);
                            z.getWorld().playSound(blockLoc, Sound.BLOCK_ANVIL_PLACE, 0.35f, 1.65f);
                            z.getWorld().spawnParticle(Particle.CRIT, blockLoc, 10, 0.25, 0.25, 0.25, 0.05);
                            if (attackerPlayer != null) {
                                stateManager.get(attackerPlayer).pushToast(
                                        Component.text("Гвардієць відбив удар щитом (-60%)! Штовхніть [F] або бийте в спину!", NamedTextColor.AQUA),
                                        2300L
                                );
                            }
                        }
                    }
                }
            }

            // Screamer alarm shriek on taking damage
            if (type == ZombieArchetype.SCREAMER) {
                triggerScreamerShriek(z, attackerPlayer);
            }

            // Fallen King summons Royal Guard retainers once when dropping below 50% HP
            if (type == ZombieArchetype.FALLEN_KING
                    && (z.getHealth() - event.getFinalDamage()) <= type.maxHealth * 0.50
                    && summonedRetainers.add(z.getUniqueId())) {
                Location kingLoc = z.getLocation();
                kingLoc.getWorld().playSound(kingLoc, Sound.EVENT_RAID_HORN, 2.0f, 0.75f);
                kingLoc.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, kingLoc.clone().add(0, 1.2, 0), 30, 0.6, 0.6, 0.6, 0.04);
                spawnArchetype(kingLoc.clone().add(1.8, 0, 1.2), ZombieArchetype.ROYAL_GUARD);
                spawnArchetype(kingLoc.clone().add(-1.8, 0, -1.2), ZombieArchetype.ROYAL_GUARD);
                if (attackerPlayer != null) {
                    stateManager.get(attackerPlayer).pushToast(
                            Component.text("Полеглий Володар скликає Королівську Гвардію!", NamedTextColor.GOLD),
                            3200L
                    );
                }
            }

            // Leg-Crippling Mechanic: hitting a standing SHAMBLER or RUNNER below 40% HP with a heavy weapon can shatter legs into CRAWLER
            if ((type == ZombieArchetype.SHAMBLER || type == ZombieArchetype.RUNNER) && attackerPlayer != null) {
                double remainingHp = z.getHealth() - event.getFinalDamage();
                if (remainingHp > 0.5 && remainingHp <= type.maxHealth * 0.40) {
                    ItemStack weapon = attackerPlayer.getInventory().getItemInMainHand();
                    if (isHeavyCripplingWeapon(weapon) && random.nextInt(100) < 48) {
                        crippleIntoCrawler(z, remainingHp, attackerPlayer);
                    }
                }
            }

            // Update nameplate on damage next tick
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (z.isValid() && !z.isDead()) {
                    ZombieArchetype currentType = getArchetype(z);
                    if (currentType != null) {
                        updateNameplate(z, currentType, true);
                    }
                }
            });
            return;
        }

        // 2. Zombie hitting a Player (Archetype Special Melee Effects)
        if (event.getEntity() instanceof Player victim && event.getDamager() instanceof Zombie attacker) {
            ZombieArchetype type = getArchetype(attacker);
            if (type == null) return;

            PlayerSurvivalState st = stateManager.get(victim);

            // Bonus infection risk from specialized plague carriers
            if (type.infectionBonus > 0 && st.bleeding) {
                st.pendingInfectionRisk = Math.min(100, st.pendingInfectionRisk + type.infectionBonus);
                st.woundInfectionDelay = Math.max(st.woundInfectionDelay, 20);
            }

            switch (type) {
                case INQUISITOR -> {
                    victim.setFireTicks(Math.max(victim.getFireTicks(), 60));
                    victim.getWorld().playSound(victim.getLocation(), Sound.ITEM_FIRECHARGE_USE, 1.0f, 1.1f);
                    victim.getWorld().spawnParticle(Particle.FLAME, victim.getLocation().add(0, 1.0, 0), 16, 0.3, 0.4, 0.3, 0.03);
                    st.pushToast(Component.text("Інквізитор підпалив вас освяченим полум'ям!", NamedTextColor.GOLD), 2600L);
                }
                case BUTCHER -> {
                    if (random.nextInt(100) < 55) {
                        int armOrTorso = random.nextBoolean() ? PlayerSurvivalState.LIMB_TORSO
                                : (random.nextBoolean() ? PlayerSurvivalState.LIMB_LEFT_ARM : PlayerSurvivalState.LIMB_RIGHT_ARM);
                        if (st.limbWound[armOrTorso] != PlayerSurvivalState.WOUND_BITE
                                && st.limbWound[armOrTorso] != PlayerSurvivalState.WOUND_FRACTURE) {
                            st.limbWound[armOrTorso] = PlayerSurvivalState.WOUND_LACERATION;
                            st.limbBandaged[armOrTorso] = false;
                            st.limbStitched[armOrTorso] = false;
                            st.bleeding = true;
                            st.bleedingSeverity = 2;
                            st.pendingInfectionRisk = Math.max(st.pendingInfectionRisk, 25);
                            st.woundInfectionDelay = Math.max(st.woundInfectionDelay, 25);
                            st.syncAggregateConditions();
                            victim.getWorld().playSound(victim.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.1f, 0.65f);
                            st.pushToast(Component.text("Тесак Різника розсік плоть! Глибока рвана рана!", NamedTextColor.DARK_RED), 3000L);
                        }
                    }
                }
                case CRAWLER -> {
                    int leg = random.nextBoolean() ? PlayerSurvivalState.LIMB_LEFT_LEG : PlayerSurvivalState.LIMB_RIGHT_LEG;
                    st.limbHealth[leg] = Math.max(0.0, st.limbHealth[leg] - 12.0);
                    if (st.limbWound[leg] == PlayerSurvivalState.WOUND_NONE && random.nextInt(100) < 55) {
                        st.limbWound[leg] = random.nextBoolean()
                                ? PlayerSurvivalState.WOUND_LACERATION
                                : PlayerSurvivalState.WOUND_SCRATCH;
                        st.limbBandaged[leg] = false;
                        st.syncAggregateConditions();
                    }
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1, false, true, true));
                    st.pushToast(Component.text("Повзучий Каліка вп'явся у гомілку! Нога кровить!", NamedTextColor.RED), 2600L);
                }
                case EXECUTIONER -> {
                    if (victim.isBlocking()) {
                        victim.setCooldown(Material.SHIELD, 100);
                        victim.getWorld().playSound(victim.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.3f, 0.8f);
                    }
                    Vector kb = victim.getLocation().toVector().subtract(attacker.getLocation().toVector()).setY(0);
                    if (kb.lengthSquared() > 0.0001) {
                        kb.normalize().multiply(0.85).setY(0.32);
                        victim.setVelocity(kb);
                    }
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 45, 1, false, true, true));
                    victim.getWorld().playSound(victim.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.65f, 0.7f);
                    st.pushToast(Component.text("Королівський Кат пробив захист і збив вас з ніг!", NamedTextColor.DARK_RED), 2800L);
                }
                case FALLEN_KING -> {
                    st.panicLevel = Math.min(100, st.panicLevel + 18);
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 80, 0, false, true, true));
                    victim.getWorld().playSound(victim.getLocation(), Sound.ENTITY_WITHER_BREAK_BLOCK, 0.6f, 0.8f);
                    st.pushToast(Component.text("Клинок Полеглого Володаря вселяє жах у серце!", NamedTextColor.GOLD), 2800L);
                }
                default -> {}
            }
        }
    }

    private boolean isHeavyCripplingWeapon(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        if (CustomItems.isCustomItem(item, "crowbar")) return true;
        String name = item.getType().name();
        return name.endsWith("_AXE")
                || name.endsWith("_PICKAXE")
                || name.endsWith("_SHOVEL")
                || name.endsWith("_SWORD")
                || name.equals("MACE")
                || name.equals("TRIDENT");
    }

    private void crippleIntoCrawler(Zombie z, double remainingHp, Player attacker) {
        Location loc = z.getLocation();
        loc.getWorld().playSound(loc, Sound.ENTITY_TURTLE_EGG_CRACK, 1.35f, 0.75f);
        loc.getWorld().playSound(loc, Sound.BLOCK_BONE_BLOCK_BREAK, 1.1f, 0.8f);
        loc.getWorld().spawnParticle(
                Particle.DUST,
                loc.clone().add(0, 0.35, 0),
                18, 0.25, 0.2, 0.25,
                new Particle.DustOptions(Color.fromRGB(150, 15, 15), 1.4f)
        );

        applyArchetype(z, ZombieArchetype.CRAWLER);
        double newHp = Math.min(ZombieArchetype.CRAWLER.maxHealth, Math.max(2.0, remainingHp));
        z.setHealth(newHp);
        updateNameplate(z, ZombieArchetype.CRAWLER, true);

        stateManager.get(attacker).pushToast(
                Component.text("Хрускіт кісток! Ви перебили мерцю ноги — тепер він повзе!", NamedTextColor.GOLD),
                2600L
        );
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onUndeadProjectileHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Snowball ball)) return;
        String projType = ball.getPersistentDataContainer().get(projectileTypeKey, PersistentDataType.STRING);
        if (projType == null) return;

        Location hitLoc = ball.getLocation();
        World w = hitLoc.getWorld();
        if (w == null) return;

        if ("spitter_bile".equals(projType)) {
            w.playSound(hitLoc, Sound.ENTITY_SLIME_SQUISH, 1.5f, 0.7f);
            w.playSound(hitLoc, Sound.BLOCK_LAVA_EXTINGUISH, 0.8f, 1.4f);
            w.spawnParticle(Particle.ITEM_SLIME, hitLoc, 24, 0.6, 0.4, 0.6, 0.08);

            for (Entity nearby : w.getNearbyEntities(hitLoc, 2.3, 2.0, 2.3)) {
                if (nearby instanceof Player p && p.getGameMode() == GameMode.SURVIVAL) {
                    p.damage(3.5, ball.getShooter() instanceof Entity shooter ? shooter : null);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 60, 0, false, true, true));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 90, 0, false, true, true));
                    PlayerSurvivalState st = stateManager.get(p);
                    st.bloodContamination = Math.min(100.0, st.bloodContamination + 14.0);
                    if (st.bleeding) {
                        st.pendingInfectionRisk = Math.min(100, st.pendingInfectionRisk + 18);
                        st.woundInfectionDelay = Math.max(st.woundInfectionDelay, 18);
                    }
                    st.pushToast(Component.text("Їдка жовч Плювальника опекла вас! Змийте отруту!", NamedTextColor.GREEN), 2800L);
                }
            }
        } else if ("plague_vapor".equals(projType)) {
            w.playSound(hitLoc, Sound.ENTITY_SPLASH_POTION_BREAK, 1.3f, 0.75f);
            AreaEffectCloud cloud = (AreaEffectCloud) w.spawnEntity(hitLoc, EntityType.AREA_EFFECT_CLOUD);
            cloud.setDuration(70);
            cloud.setRadius(2.4f);
            cloud.setColor(Color.fromRGB(40, 95, 65));
            cloud.addCustomEffect(new PotionEffect(PotionEffectType.WEAKNESS, 80, 0), true);
            cloud.addCustomEffect(new PotionEffect(PotionEffectType.POISON, 50, 0), true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerShoveEscapeGrab(PlayerSwapHandItemsEvent event) {
        Player p = event.getPlayer();
        PotionEffect slow = p.getPotionEffect(PotionEffectType.SLOWNESS);
        if (slow != null && slow.getAmplifier() >= 4) {
            p.removePotionEffect(PotionEffectType.SLOWNESS);
        }
    }

    private void triggerScreamerShriek(Zombie screamer, Player cause) {
        long now = System.currentTimeMillis();
        Long last = screamCooldowns.get(screamer.getUniqueId());
        if (last != null && now - last < 15000L) return;
        screamCooldowns.put(screamer.getUniqueId(), now);

        Location loc = screamer.getLocation();
        loc.getWorld().playSound(loc, Sound.ENTITY_GHAST_SCREAM, 2.0f, 1.35f);
        loc.getWorld().playSound(loc, Sound.BLOCK_BELL_RESONATE, 1.4f, 0.7f);
        loc.getWorld().spawnParticle(Particle.SONIC_BOOM, loc.clone().add(0, 1.5, 0), 1);
        noiseBus.emitNoise(cause, loc, cfg.screamerAlertRadius);
        if (cause != null) {
            stateManager.get(cause).pushToast(Component.text("Вісник Мору зчинив тривогу! Орда суне сюди!", NamedTextColor.DARK_RED), 3000L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onZombieDeath(EntityDeathEvent event) {
        UUID id = event.getEntity().getUniqueId();
        screamCooldowns.remove(id);
        stakeCooldowns.remove(id);
        lungeCooldowns.remove(id);
        spitCooldowns.remove(id);
        chantCooldowns.remove(id);
        bashBonusCooldowns.remove(id);
        summonedRetainers.remove(id);

        if (!(event.getEntity() instanceof Zombie z)) return;
        Player killer = z.getKiller();
        if (killer != null) {
            stateManager.get(killer).zombiesKilled++;
        }

        ZombieArchetype type = getArchetype(z);
        if (type == null) return;

        List<ItemStack> drops = event.getDrops();

        switch (type) {
            case BLOATER -> {
                Location loc = z.getLocation();
                loc.getWorld().playSound(loc, Sound.ENTITY_SLIME_SQUISH, 2.0f, 0.55f);
                loc.getWorld().spawnParticle(Particle.ITEM_SLIME, loc.clone().add(0, 0.8, 0), 28, 0.7, 0.5, 0.7, 0.1);

                AreaEffectCloud cloud = (AreaEffectCloud) loc.getWorld().spawnEntity(loc, EntityType.AREA_EFFECT_CLOUD);
                cloud.setDuration(100);
                cloud.setRadius((float) cfg.bloaterCloudRadius);
                cloud.setColor(Color.fromRGB(70, 125, 45));
                cloud.addCustomEffect(new PotionEffect(PotionEffectType.NAUSEA, 120, 0), true);
                cloud.addCustomEffect(new PotionEffect(PotionEffectType.POISON, 60, 0), true);

                for (Entity nearby : loc.getWorld().getNearbyEntities(loc, cfg.bloaterCloudRadius, 2.5, cfg.bloaterCloudRadius)) {
                    if (nearby instanceof Player p) {
                        PlayerSurvivalState st = stateManager.get(p);
                        if (st.bleeding) {
                            st.pendingInfectionRisk = Math.min(100, st.pendingInfectionRisk + 25);
                            st.woundInfectionDelay = 15;
                            p.sendMessage(Component.text("Трупний гній потрапив у відкриту рану! Терміново дезінфікуйте!", NamedTextColor.DARK_RED));
                        }
                    }
                }
                noiseBus.emitNoise(killer, loc, 24.0);
                if (random.nextInt(100) < 35) {
                    drops.add(CustomItems.createFermentedMash());
                }
            }
            case ARMORED -> {
                ItemStack scrap = CustomItems.createIronScrap();
                scrap.setAmount(1 + random.nextInt(3));
                drops.add(scrap);
                if (random.nextInt(100) < 25) {
                    drops.add(CustomItems.createWhetstone());
                }
            }
            case PLAGUE_DOCTOR -> {
                int medRoll = random.nextInt(100);
                if (medRoll < 32) {
                    drops.add(CustomItems.createSurgicalNeedle());
                } else if (medRoll < 62) {
                    drops.add(CustomItems.createCleanBandage());
                } else if (medRoll < 84) {
                    drops.add(CustomItems.createPainkillerTincture());
                } else {
                    drops.add(CustomItems.createHerbalPoultice());
                }
                if (random.nextInt(100) < 40) {
                    drops.add(CustomItems.createHerbalPoultice());
                }
            }
            case MINER -> {
                ItemStack scrap = CustomItems.createIronScrap();
                scrap.setAmount(1 + random.nextInt(2));
                drops.add(scrap);
                if (random.nextInt(100) < 55) {
                    drops.add(CustomItems.createPurifiedCharcoal());
                } else {
                    drops.add(new ItemStack(Material.COAL, 1 + random.nextInt(2)));
                }
                if (random.nextInt(100) < 45) {
                    drops.add(CustomItems.createWhetstone());
                } else {
                    drops.add(new ItemStack(Material.FLINT, 1 + random.nextInt(2)));
                }
            }
            case BUTCHER -> {
                if (random.nextInt(100) < 55) {
                    drops.add(CustomItems.createSmokedMeat());
                } else {
                    drops.add(new ItemStack(Material.BEEF, 1 + random.nextInt(2)));
                }
                if (random.nextInt(100) < 35) {
                    drops.add(createDamagedGear(Material.IRON_AXE, 0.55));
                }
            }
            case INQUISITOR -> {
                if (random.nextInt(100) < 50) {
                    drops.add(CustomItems.createSignalTorch());
                } else {
                    drops.add(new ItemStack(Material.TORCH, 2 + random.nextInt(3)));
                }
                if (random.nextInt(100) < 30) {
                    drops.add(CustomItems.createMoonshine());
                }
            }
            case ROYAL_GUARD -> {
                ItemStack scrap = CustomItems.createIronScrap();
                scrap.setAmount(2 + random.nextInt(2));
                drops.add(scrap);
                if (random.nextInt(100) < 45) drops.add(CustomItems.createLockpick());
                if (random.nextInt(100) < 45) drops.add(CustomItems.createWhetstone());
                if (random.nextInt(100) < 40) drops.add(CustomItems.createCleanBandage());
                if (random.nextInt(100) < 30) {
                    drops.add(createDamagedGear(random.nextBoolean() ? Material.IRON_SWORD : Material.IRON_CHESTPLATE, 0.45));
                }
            }
            case EXECUTIONER -> {
                ItemStack scrap = CustomItems.createIronScrap();
                scrap.setAmount(3 + random.nextInt(3));
                drops.add(scrap);
                drops.add(CustomItems.createWhetstone());
                drops.add(CustomItems.createCleanBandage());
                if (random.nextInt(100) < 60) drops.add(CustomItems.createLockpick());
                if (random.nextInt(100) < 50) drops.add(CustomItems.createPainkillerTincture());
                drops.add(createDamagedGear(Material.IRON_AXE, 0.35));
            }
            case FALLEN_KING -> {
                ItemStack scrap = CustomItems.createIronScrap();
                scrap.setAmount(4 + random.nextInt(4));
                drops.add(scrap);
                drops.add(CustomItems.createSurgicalNeedle());
                drops.add(CustomItems.createPainkillerTincture());
                drops.add(CustomItems.createWhetstone());
                drops.add(CustomItems.createLockpick());
                drops.add(CustomItems.createCleanBandage());
                drops.add(CustomItems.createSmokedMeat());
                drops.add(createDamagedGear(Material.IRON_CHESTPLATE, 0.25));
                drops.add(createDamagedGear(Material.IRON_SWORD, 0.20));
            }
            case NECRO_PRIEST -> {
                if (random.nextBoolean()) {
                    drops.add(CustomItems.createHerbalTea());
                } else {
                    drops.add(CustomItems.createPainkillerTincture());
                }
                if (random.nextInt(100) < 40) {
                    drops.add(CustomItems.createCleanBandage());
                }
            }
            case SPITTER -> {
                if (random.nextInt(100) < 55) {
                    drops.add(CustomItems.createHerbalPoultice());
                } else {
                    drops.add(CustomItems.createPurifiedCharcoal());
                }
            }
            case STALKER -> {
                if (random.nextInt(100) < 45) {
                    drops.add(CustomItems.createLockpick());
                } else if (random.nextInt(100) < 50) {
                    drops.add(CustomItems.createSmokedMeat());
                }
            }
            case SCREAMER -> {
                if (random.nextInt(100) < 50) {
                    drops.add(CustomItems.createDecoyStone());
                }
                if (random.nextInt(100) < 30) {
                    drops.add(CustomItems.createCleanBandage());
                }
            }
            case CRAWLER -> {
                if (random.nextInt(100) < 35) {
                    drops.add(random.nextBoolean() ? CustomItems.createDirtyBandage() : CustomItems.createSplint());
                }
            }
            default -> {}
        }

        if (bloodMoonActive && random.nextInt(100) < 25) {
            drops.add(CustomItems.createDirtyBandage());
        }
    }

    private ItemStack createDamagedGear(Material mat, double wearFraction) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof Damageable dmg && mat.getMaxDurability() > 0) {
            dmg.setDamage(Math.min(mat.getMaxDurability() - 5, (int) (mat.getMaxDurability() * wearFraction)));
            stack.setItemMeta(dmg);
        }
        return stack;
    }

    @Override
    public void run() {
        World world = Bukkit.getWorld(cfg.worldName);
        if (world == null) return;

        long now = System.currentTimeMillis();
        boolean daylight = world.getTime() < 12500L && !world.hasStorm();

        for (LivingEntity entity : world.getLivingEntities()) {
            if (!(entity instanceof Zombie z) || z.isDead()) continue;

            ZombieArchetype type = getArchetype(z);
            if (type == null) continue;

            // 1. Shamblers move slower under bright sun without bursting into unrealistic flames
            if (daylight && type == ZombieArchetype.SHAMBLER) {
                z.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 0, false, false, false));
            }

            // 2. Dynamic Custom Nameplate visibility when players are close or zombie is damaged
            boolean playerNear = false;
            for (Player p : world.getPlayers()) {
                if (p.getLocation().distanceSquared(z.getLocation()) <= 81.0) { // 9 blocks
                    playerNear = true;
                    break;
                }
            }
            updateNameplate(z, type, playerNear);

            // 3. Wooden stakes defense check beneath/around zombie
            Block blockAt = z.getLocation().getBlock();
            if (blockAt.getType() == Material.OAK_FENCE || blockAt.getRelative(0, -1, 0).getType() == Material.OAK_FENCE) {
                Long lastStake = stakeCooldowns.get(z.getUniqueId());
                if (lastStake == null || now - lastStake >= 1000L) {
                    stakeCooldowns.put(z.getUniqueId(), now);
                    z.damage(2.5);
                    z.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 2, false, false, false));
                }
            }

            // 4. Active Archetype Special Abilities
            tickArchetypeSpecials(z, type, world, now, daylight);

            // 5. Barricade siege: check nearby doors/windows in front of mob
            if (z.getTarget() != null || z.hasAI()) {
                barricadeManager.tryZombieBashNearby(z);
                if (type.barricadeBashMultiplier >= 1.8) {
                    tryBonusBarricadeSiege(z, type, now);
                }
            }
        }

        // 6. Swarm Grab / Clinch Mechanic: 3+ zombies within 2.2 blocks pin the player
        tickSwarmGrabMechanic(world, now);
    }

    private void tickArchetypeSpecials(Zombie z, ZombieArchetype type, World world, long now, boolean daylight) {
        LivingEntity target = z.getTarget();

        // Stalker blood-scent hunting at night when lacking a target
        if (type == ZombieArchetype.STALKER && target == null && !daylight) {
            for (Player p : world.getPlayers()) {
                if (p.isDead() || p.getGameMode() != GameMode.SURVIVAL) continue;
                PlayerSurvivalState st = stateManager.get(p);
                if ((st.bleeding || st.bloodContamination >= 30.0)
                        && p.getLocation().distanceSquared(z.getLocation()) <= 676.0) { // 26 blocks
                    z.setTarget(p);
                    target = p;
                    break;
                }
            }
        }

        // Necro-Priest dark chant every 6 seconds (buffs zombies within 14 blocks with SPEED I and STRENGTH I + soul particles)
        if (type == ZombieArchetype.NECRO_PRIEST) {
            Long lastChant = chantCooldowns.get(z.getUniqueId());
            if (lastChant == null || now - lastChant >= 6000L) {
                chantCooldowns.put(z.getUniqueId(), now);
                Location priestLoc = z.getLocation();
                int buffed = 0;
                for (Entity nearby : world.getNearbyEntities(priestLoc, 14.0, 5.0, 14.0)) {
                    if (nearby instanceof Zombie ally && !ally.isDead() && !ally.getUniqueId().equals(z.getUniqueId())) {
                        ally.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 140, 0, false, false, true));
                        ally.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 140, 0, false, false, true));
                        world.spawnParticle(Particle.SOUL, ally.getLocation().add(0, 1.3, 0), 5, 0.25, 0.3, 0.25, 0.02);
                        buffed++;
                    }
                }
                if (buffed > 0 || target != null) {
                    world.playSound(priestLoc, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1.1f, 0.6f);
                    world.spawnParticle(Particle.SOUL_FIRE_FLAME, priestLoc.clone().add(0, 1.5, 0), 18, 0.4, 0.4, 0.4, 0.03);
                }
            }
        }

        if (!(target instanceof Player targetPlayer) || targetPlayer.isDead()) {
            return;
        }

        double dist = z.getLocation().distance(targetPlayer.getLocation());

        // Runner & Stalker leap/lunge when 3.5..7.0 blocks away
        if ((type == ZombieArchetype.RUNNER || type == ZombieArchetype.STALKER)
                && dist >= 3.5 && dist <= 7.0
                && !z.hasPotionEffect(PotionEffectType.SLOWNESS)) {
            long cooldownMs = (type == ZombieArchetype.STALKER) ? 5500L : 7500L;
            Long lastLunge = lungeCooldowns.get(z.getUniqueId());
            if (lastLunge == null || now - lastLunge >= cooldownMs) {
                lungeCooldowns.put(z.getUniqueId(), now);
                Vector dir = targetPlayer.getLocation().toVector().subtract(z.getLocation().toVector()).setY(0);
                if (dir.lengthSquared() > 0.001) {
                    double speed = (type == ZombieArchetype.STALKER) ? 0.90 : 0.76;
                    dir.normalize().multiply(speed).setY(0.32);
                    z.setVelocity(dir);
                    world.playSound(z.getLocation(), Sound.ENTITY_PHANTOM_BITE, 1.0f, 1.2f);
                    world.spawnParticle(Particle.CLOUD, z.getLocation().add(0, 0.5, 0), 8, 0.25, 0.15, 0.25, 0.03);
                }
            }
        }

        // Spitter fires acidic bile projectiles at targeted players 4..13 blocks away
        if (type == ZombieArchetype.SPITTER && dist >= 4.0 && dist <= 13.0 && z.hasLineOfSight(targetPlayer)) {
            Long lastSpit = spitCooldowns.get(z.getUniqueId());
            if (lastSpit == null || now - lastSpit >= 4500L) {
                spitCooldowns.put(z.getUniqueId(), now);
                launchUndeadProjectile(z, targetPlayer, "spitter_bile", Sound.ENTITY_LLAMA_SPIT);
            }
        }

        // Plague Doctor tosses plague vapor vials at 4..10 blocks
        if (type == ZombieArchetype.PLAGUE_DOCTOR && dist >= 4.0 && dist <= 10.0 && z.hasLineOfSight(targetPlayer)) {
            Long lastThrow = spitCooldowns.get(z.getUniqueId());
            if (lastThrow == null || now - lastThrow >= 7500L) {
                spitCooldowns.put(z.getUniqueId(), now);
                launchUndeadProjectile(z, targetPlayer, "plague_vapor", Sound.ENTITY_WITCH_THROW);
            }
        }
    }

    private void launchUndeadProjectile(Zombie shooter, Player target, String tag, Sound sound) {
        Location eye = shooter.getEyeLocation();
        Vector toTarget = target.getEyeLocation().subtract(0, 0.25, 0).toVector().subtract(eye.toVector());
        double dist = toTarget.length();
        Vector vel = toTarget.normalize().multiply(Math.min(1.35, 0.85 + dist * 0.035));
        vel.setY(vel.getY() + 0.12);

        shooter.swingMainHand();
        eye.getWorld().playSound(eye, sound, 1.3f, 0.8f);
        eye.getWorld().spawnParticle(Particle.ITEM_SLIME, eye, 10, 0.2, 0.2, 0.2, 0.04);

        Snowball proj = shooter.launchProjectile(Snowball.class, vel);
        proj.setItem(new ItemStack( "spitter_bile".equals(tag) ? Material.SLIME_BALL : Material.SPLASH_POTION));
        proj.getPersistentDataContainer().set(projectileTypeKey, PersistentDataType.STRING, tag);
    }

    private void tryBonusBarricadeSiege(Zombie z, ZombieArchetype type, long now) {
        Long last = bashBonusCooldowns.get(z.getUniqueId());
        if (last != null && now - last < 1800L) return;

        Block center = z.getLocation().getBlock();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    Block b = center.getRelative(dx, dy, dz);
                    if (barricadeManager.isBarricaded(b)) {
                        bashBonusCooldowns.put(z.getUniqueId(), now);
                        Location bLoc = b.getLocation().add(0.5, 0.8, 0.5);
                        if (type == ZombieArchetype.INQUISITOR) {
                            b.getWorld().playSound(bLoc, Sound.ITEM_FIRECHARGE_USE, 1.0f, 0.9f);
                            b.getWorld().spawnParticle(Particle.FLAME, bLoc, 16, 0.3, 0.35, 0.3, 0.02);
                        } else if (type == ZombieArchetype.MINER) {
                            b.getWorld().playSound(bLoc, Sound.BLOCK_ANVIL_PLACE, 0.7f, 1.3f);
                            b.getWorld().spawnParticle(Particle.CRIT, bLoc, 14, 0.3, 0.3, 0.3, 0.08);
                        } else if (type == ZombieArchetype.EXECUTIONER || type == ZombieArchetype.FALLEN_KING) {
                            b.getWorld().playSound(bLoc, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 1.2f, 0.7f);
                        }
                        return;
                    }
                }
            }
        }
    }

    private void tickSwarmGrabMechanic(World world, long now) {
        swarmGrabCooldowns.entrySet().removeIf(e -> e.getValue() < now);

        for (Player player : world.getPlayers()) {
            if (player.isDead() || player.getGameMode() != GameMode.SURVIVAL) continue;
            if (swarmGrabCooldowns.containsKey(player.getUniqueId())) continue;

            Location pLoc = player.getLocation();
            int grabbingZombies = 0;
            for (Entity entity : world.getNearbyEntities(pLoc, 2.2, 2.0, 2.2)) {
                if (entity instanceof Zombie z && !z.isDead()) {
                    PotionEffect slow = z.getPotionEffect(PotionEffectType.SLOWNESS);
                    if (slow != null && slow.getAmplifier() >= 2) {
                        continue; // Staggered zombies cannot grab
                    }
                    if (z.getLocation().distanceSquared(pLoc) <= 2.2 * 2.2) {
                        grabbingZombies++;
                    }
                }
            }

            if (grabbingZombies >= 3) {
                swarmGrabCooldowns.put(player.getUniqueId(), now + 8000L);
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 4, false, true, true));
                world.playSound(pLoc, Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.2f, 0.65f);
                world.playSound(pLoc, Sound.ENTITY_ZOMBIE_INFECT, 0.9f, 0.75f);
                stateManager.get(player).pushToast(
                        Component.text("Вас схопила юрба мерців! Натисніть [F] для поштовху!", NamedTextColor.DARK_RED),
                        3000L
                );
            }
        }
    }

    public void sweepBlockedMobs(World world) {
        if (!cfg.blockNonThematicMobs || world == null) return;
        for (LivingEntity e : world.getLivingEntities()) {
            if (BLOCKED_MONSTERS.contains(e.getType()) || (e instanceof Zombie && isInSafeOutpost(e.getLocation()))) {
                e.remove();
            }
        }
    }

    private boolean isTorchOrLantern(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        Material m = item.getType();
        return m == Material.TORCH || m == Material.SOUL_TORCH || m == Material.LANTERN || m == Material.SOUL_LANTERN;
    }
}
