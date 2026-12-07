package com.yunexal.zomboid.zombies;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

public class ZombieHordeAndSensoryManager extends BukkitRunnable implements Listener {

    public static final class SensoryMemory {
        public final UUID targetUuid;
        public Location lastKnownLocation;
        public long lastSeenAt;
        public boolean investigating;

        public SensoryMemory(UUID targetUuid, Location lastKnownLocation, long lastSeenAt) {
            this.targetUuid = targetUuid;
            this.lastKnownLocation = lastKnownLocation;
            this.lastSeenAt = lastSeenAt;
            this.investigating = false;
        }
    }

    private record DeathSpot(Location location, long timestamp) {}

    private static final Particle.DustOptions BLOOD_SCENT_DUST =
            new Particle.DustOptions(Color.fromRGB(165, 15, 15), 1.15f);

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final NoiseBus noiseBus;
    private final ZombieDirector zombieDirector;

    private final NamespacedKey dormantKey;
    private final NamespacedKey corpseTagKey;
    private final NamespacedKey barricadeDisplayKey;

    private final Set<UUID> dormantZombies = ConcurrentHashMap.newKeySet();
    private final Map<UUID, SensoryMemory> lastKnownTargets = new ConcurrentHashMap<>();
    private final Map<UUID, Long> packRallyCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> glassBreachCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> scentWarningCooldowns = new ConcurrentHashMap<>();
    private final Queue<DeathSpot> recentDeathSpots = new ConcurrentLinkedQueue<>();

    private final Random random = new Random();
    private int tickCounter = 0;

    public ZombieHordeAndSensoryManager(Plugin plugin, ZomboidConfig cfg, StateManager stateManager,
                                        NoiseBus noiseBus, ZombieDirector zombieDirector) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.noiseBus = noiseBus;
        this.zombieDirector = zombieDirector;
        this.dormantKey = new NamespacedKey(plugin, "zomboid_dormant_ambush");
        this.corpseTagKey = new NamespacedKey(plugin, "zomboid_corpse_owner");
        this.barricadeDisplayKey = new NamespacedKey(plugin, "barricade_block_key");
    }

    public boolean isDormant(Zombie zombie) {
        if (zombie == null) return false;
        if (dormantZombies.contains(zombie.getUniqueId())) return true;
        Byte flag = zombie.getPersistentDataContainer().get(dormantKey, PersistentDataType.BYTE);
        if (flag != null && flag == (byte) 1) {
            dormantZombies.add(zombie.getUniqueId());
            return true;
        }
        return false;
    }

    public void enterDormantState(Zombie zombie) {
        dormantZombies.add(zombie.getUniqueId());
        zombie.getPersistentDataContainer().set(dormantKey, PersistentDataType.BYTE, (byte) 1);
        zombie.setTarget(null);
        zombie.setAI(false);
        zombie.setSilent(true);
        zombie.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, Integer.MAX_VALUE, 255, false, false, false));
        Location loc = zombie.getLocation();
        zombie.setRotation(loc.getYaw(), 68.0f);
    }

    public void wakeDormantZombie(Zombie zombie, Player trigger) {
        if (!isDormant(zombie)) return;
        dormantZombies.remove(zombie.getUniqueId());
        zombie.getPersistentDataContainer().remove(dormantKey);

        zombie.setAI(true);
        zombie.setSilent(false);
        zombie.removePotionEffect(PotionEffectType.SLOWNESS);

        Location zLoc = zombie.getLocation();
        World world = zLoc.getWorld();
        if (world != null) {
            world.playSound(zLoc, Sound.ENTITY_ZOMBIE_INFECT, 1.8f, 0.75f);
            world.spawnParticle(Particle.SOUL, zLoc.clone().add(0, 1.0, 0), 14, 0.35, 0.4, 0.35, 0.03);
        }

        if (trigger != null && trigger.isOnline() && !trigger.isDead()) {
            Vector dir = trigger.getLocation().toVector().subtract(zLoc.toVector());
            dir.setY(0.0);
            if (dir.lengthSquared() > 0.001) {
                dir.normalize().multiply(0.55).setY(0.26);
                zombie.setVelocity(dir);
            }
            zombie.setTarget(trigger);
            lastKnownTargets.put(zombie.getUniqueId(),
                    new SensoryMemory(trigger.getUniqueId(), trigger.getLocation().clone(), System.currentTimeMillis()));
            stateManager.get(trigger).pushToast(
                    Component.text("Мрець прикидався мертвим і кинувся на вас!", NamedTextColor.DARK_RED), 2800L);
            noiseBus.emitNoise(trigger, zLoc, 12.0);
            rallyPackAround(zombie, trigger.getLocation(), trigger);
        } else {
            noiseBus.emitNoise(null, zLoc, 10.0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onZombieSpawn(CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof Zombie zombie)) return;
        Location loc = event.getLocation();
        World world = loc.getWorld();
        if (world == null || !world.getName().equals(cfg.worldName)) return;
        if (zombieDirector.isInSafeOutpost(loc)) return;
        if (zombie.getPersistentDataContainer().has(corpseTagKey, PersistentDataType.STRING)) return;

        // 1. Dormant / "Playing Dead" Ambush Zombies inside Buildings (18% chance under a roof)
        int highestY = world.getHighestBlockYAt(loc);
        if (highestY > loc.getBlockY() + 2 && random.nextInt(100) < 18) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (zombie.isValid() && !zombie.isDead()) {
                    enterDormantState(zombie);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onZombieTarget(EntityTargetLivingEntityEvent event) {
        if (!(event.getEntity() instanceof Zombie zombie)) return;

        if (isDormant(zombie)) {
            if (event.getTarget() instanceof Player player && isValidSurvivalTarget(player)) {
                double distSq = zombie.getLocation().distanceSquared(player.getLocation());
                PlayerSurvivalState st = stateManager.get(player);
                if (distSq <= 16.0 || (st.getActiveNoiseRadius() > 8.0 && distSq <= st.getActiveNoiseRadius() * st.getActiveNoiseRadius())) {
                    wakeDormantZombie(zombie, player);
                    return;
                }
            }
            event.setCancelled(true);
            return;
        }

        if (event.getTarget() instanceof Player player && isValidSurvivalTarget(player)) {
            long now = System.currentTimeMillis();
            lastKnownTargets.put(zombie.getUniqueId(),
                    new SensoryMemory(player.getUniqueId(), player.getLocation().clone(), now));
            rallyPackAround(zombie, player.getLocation(), player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDormantDamaged(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Zombie zombie)) return;
        if (!isDormant(zombie)) return;

        Player attacker = null;
        if (event instanceof EntityDamageByEntityEvent byEntity && byEntity.getDamager() instanceof Player p) {
            attacker = p;
        }
        wakeDormantZombie(zombie, attacker);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Location loc = event.getEntity().getLocation();
        if (loc.getWorld() != null && loc.getWorld().getName().equals(cfg.worldName)) {
            recordDeathSpot(loc);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDeath(EntityDeathEvent event) {
        UUID id = event.getEntity().getUniqueId();
        dormantZombies.remove(id);
        lastKnownTargets.remove(id);
        packRallyCooldowns.remove(id);
        glassBreachCooldowns.remove(id);

        if (!(event.getEntity() instanceof Zombie)) {
            Location loc = event.getEntity().getLocation();
            if (loc.getWorld() != null && loc.getWorld().getName().equals(cfg.worldName)) {
                recordDeathSpot(loc);
            }
        }
    }

    public void recordDeathSpot(Location loc) {
        if (loc == null || loc.getWorld() == null) return;
        recentDeathSpots.add(new DeathSpot(loc.clone(), System.currentTimeMillis()));
    }

    @Override
    public void run() {
        World world = Bukkit.getWorld(cfg.worldName);
        if (world == null) return;

        tickCounter++;
        long now = System.currentTimeMillis();

        // Prune expired death spots older than 10 minutes
        pruneDeathSpots(now);

        // 2. Blood Scent Tracking every 3 ticks (when run() is scheduled every 20 ticks, i.e., every 3 seconds)
        if (tickCounter % 3 == 0) {
            processBloodScentTracking(world, now);
        }

        for (LivingEntity entity : world.getLivingEntities()) {
            if (!(entity instanceof Zombie zombie) || zombie.isDead()) continue;
            if (zombie.getPersistentDataContainer().has(corpseTagKey, PersistentDataType.STRING)) continue;

            // 1. Check Dormant Ambush Zombies
            if (isDormant(zombie)) {
                tickDormantZombie(zombie);
                continue;
            }

            // 3. Sensory Memory & Last-Known-Position Investigation
            tickSensoryMemory(zombie, now);

            LivingEntity currentTarget = zombie.getTarget();
            if (currentTarget instanceof Player targetPlayer && isValidSurvivalTarget(targetPlayer)) {
                // 4. Pack Flocking & Alpha Horde Rally
                rallyPackAround(zombie, targetPlayer.getLocation(), targetPlayer);

                // 5. Window Crash & Glass Breaching
                tryBreachWindowGlass(zombie, targetPlayer, now);
            } else if (currentTarget == null) {
                // 6. Corpse Feeding Behavior for idle zombies
                tickCorpseFeeding(zombie, now);
            }
        }
    }

    private void tickDormantZombie(Zombie zombie) {
        Location zLoc = zombie.getLocation();
        World world = zLoc.getWorld();
        if (world == null) return;

        // Ensure dormant posture remains still
        if (zombie.hasAI()) {
            zombie.setAI(false);
        }

        for (Player player : world.getPlayers()) {
            if (!isValidSurvivalTarget(player)) continue;
            if (!player.getWorld().equals(world)) continue;

            double distSq = player.getLocation().distanceSquared(zLoc);
            if (distSq > 256.0) continue; // > 16 blocks away

            double dist = Math.sqrt(distSq);
            PlayerSurvivalState st = stateManager.get(player);
            double activeNoise = st.getActiveNoiseRadius();

            // Wake up if player walks within 4.0 blocks OR makes noise (> 8.0m) nearby
            boolean closeStep = dist <= 4.0;
            boolean loudNearby = activeNoise > 8.0 && dist <= Math.min(activeNoise, 14.0);

            if (closeStep || loudNearby) {
                wakeDormantZombie(zombie, player);
                return;
            }
        }
    }

    private void processBloodScentTracking(World world, long now) {
        for (Player player : world.getPlayers()) {
            if (!isValidSurvivalTarget(player)) continue;
            if (zombieDirector.isInSafeOutpost(player.getLocation())) continue;

            PlayerSurvivalState st = stateManager.get(player);
            if (!st.bleeding && st.bloodContamination < 40.0) continue;

            // Scale scent radius between 14..24 blocks based on bleeding severity and blood contamination
            double scentRange = 14.0;
            if (st.bleeding) {
                scentRange += Math.max(1, st.bleedingSeverity) * 3.5;
            }
            if (st.bloodContamination >= 40.0) {
                scentRange += ((st.bloodContamination - 40.0) / 60.0) * 3.0;
            }
            scentRange = Math.min(24.0, scentRange);

            Location pLoc = player.getLocation();
            boolean anyAlerted = false;

            Collection<Entity> nearby = world.getNearbyEntities(pLoc, scentRange, 10.0, scentRange);
            for (Entity entity : nearby) {
                if (!(entity instanceof Zombie zombie) || zombie.isDead()) continue;
                if (isDormant(zombie)) continue;
                if (zombie.getPersistentDataContainer().has(corpseTagKey, PersistentDataType.STRING)) continue;
                if (zombie.getTarget() != null) continue;

                double dist = zombie.getLocation().distance(pLoc);
                if (dist > scentRange) continue;

                // Spawn subtle crimson scent trail particles between player and zombie
                Location zEye = zombie.getEyeLocation();
                Vector toPlayer = pLoc.clone().add(0, 1.0, 0).toVector().subtract(zEye.toVector()).normalize();
                Location scentParticleLoc = zEye.add(toPlayer.multiply(0.8));
                world.spawnParticle(Particle.DUST, scentParticleLoc, 4, 0.2, 0.15, 0.2, 0.0, BLOOD_SCENT_DUST);

                if (dist <= 10.0 && zombie.hasLineOfSight(player)) {
                    zombie.setTarget(player);
                } else {
                    zombie.getPathfinder().moveTo(pLoc, 1.15);
                }

                lastKnownTargets.put(zombie.getUniqueId(),
                        new SensoryMemory(player.getUniqueId(), pLoc.clone(), now));
                anyAlerted = true;
            }

            if (anyAlerted) {
                // Spawn crimson blood drops at player's position
                world.spawnParticle(Particle.DUST, pLoc.clone().add(0, 0.9, 0), 6, 0.25, 0.3, 0.25, 0.0, BLOOD_SCENT_DUST);

                Long lastWarn = scentWarningCooldowns.get(player.getUniqueId());
                if (lastWarn == null || now - lastWarn >= 22000L) {
                    scentWarningCooldowns.put(player.getUniqueId(), now);
                    st.pushToast(Component.text("Мерці чують запах вашої крові...", NamedTextColor.DARK_RED), 3000L);
                }
            }
        }
    }

    private void tickSensoryMemory(Zombie zombie, long now) {
        LivingEntity target = zombie.getTarget();
        UUID zId = zombie.getUniqueId();

        if (target instanceof Player player) {
            if (!isValidSurvivalTarget(player) || !player.getWorld().equals(zombie.getWorld())) {
                zombie.setTarget(null);
                lastKnownTargets.remove(zId);
                return;
            }

            PlayerSurvivalState st = stateManager.get(player);
            double dist = zombie.getLocation().distance(player.getLocation());
            boolean hasLos = zombie.hasLineOfSight(player);
            boolean quietStealth = player.isSneaking() && st.getActiveNoiseRadius() < 8.0 && dist > 10.0;

            SensoryMemory mem = lastKnownTargets.computeIfAbsent(
                    zId, k -> new SensoryMemory(player.getUniqueId(), player.getLocation().clone(), now));

            if (hasLos || !quietStealth) {
                mem.lastKnownLocation = player.getLocation().clone();
                mem.lastSeenAt = now;
                mem.investigating = false;
            } else if (now - mem.lastSeenAt >= 6000L) {
                // Player broke LOS and snuck quietly for 6 seconds -> lose lock & investigate last known spot
                zombie.setTarget(null);
                mem.investigating = true;
                if (mem.lastKnownLocation != null && mem.lastKnownLocation.getWorld() != null) {
                    zombie.getPathfinder().moveTo(mem.lastKnownLocation, 1.1);
                }
                Location zLoc = zombie.getLocation();
                zLoc.getWorld().playSound(zLoc, Sound.ENTITY_ZOMBIE_AMBIENT, 1.1f, 0.7f);
                zLoc.getWorld().spawnParticle(Particle.SMOKE, zLoc.clone().add(0, 1.9, 0), 6, 0.2, 0.2, 0.2, 0.01);
            }
        } else {
            SensoryMemory mem = lastKnownTargets.get(zId);
            if (mem == null) return;

            if (now - mem.lastSeenAt > 20000L || mem.lastKnownLocation == null) {
                lastKnownTargets.remove(zId);
                return;
            }

            if (mem.investigating && zombie.getWorld().equals(mem.lastKnownLocation.getWorld())) {
                double distSq = zombie.getLocation().distanceSquared(mem.lastKnownLocation);
                if (distSq <= 4.5) {
                    // Arrived at last known location -> look around confused
                    Location zLoc = zombie.getLocation();
                    float newYaw = zLoc.getYaw() + (random.nextBoolean() ? 55.0f : -55.0f);
                    zombie.setRotation(newYaw, 10.0f);
                    zLoc.getWorld().playSound(zLoc, Sound.ENTITY_ZOMBIE_AMBIENT, 0.9f, 0.65f);
                    lastKnownTargets.remove(zId);
                } else {
                    zombie.getPathfinder().moveTo(mem.lastKnownLocation, 1.05);
                }
            }
        }
    }

    public void rallyPackAround(Zombie alpha, Location targetLoc, Player targetPlayer) {
        if (alpha == null || targetLoc == null || alpha.getWorld() == null) return;
        long now = System.currentTimeMillis();
        Long lastRally = packRallyCooldowns.get(alpha.getUniqueId());
        if (lastRally != null && now - lastRally < 4000L) return;
        packRallyCooldowns.put(alpha.getUniqueId(), now);

        Location alphaLoc = alpha.getLocation();
        Collection<Entity> nearby = alpha.getWorld().getNearbyEntities(alphaLoc, 14.0, 6.0, 14.0);
        int rallied = 0;

        for (Entity entity : nearby) {
            if (rallied >= 5) break;
            if (!(entity instanceof Zombie follower) || follower.isDead()) continue;
            if (follower.getUniqueId().equals(alpha.getUniqueId())) continue;
            if (isDormant(follower)) continue;
            if (follower.getPersistentDataContainer().has(corpseTagKey, PersistentDataType.STRING)) continue;
            if (follower.getTarget() != null) continue;

            // Offset destination slightly around the target/leader so the pack shambling looks natural
            double offsetX = (random.nextDouble() - 0.5) * 3.2;
            double offsetZ = (random.nextDouble() - 0.5) * 3.2;
            Location flockDest = targetLoc.clone().add(offsetX, 0, offsetZ);

            follower.getPathfinder().moveTo(flockDest, 1.1);
            if (targetPlayer != null && follower.getLocation().distanceSquared(targetPlayer.getLocation()) <= 64.0
                    && follower.hasLineOfSight(targetPlayer)) {
                follower.setTarget(targetPlayer);
            }
            rallied++;
        }
    }

    private void tryBreachWindowGlass(Zombie zombie, Player targetPlayer, long now) {
        Location zLoc = zombie.getLocation();
        if (zombieDirector.isInSafeOutpost(zLoc)) return;

        Long lastBreach = glassBreachCooldowns.get(zombie.getUniqueId());
        if (lastBreach != null && now - lastBreach < 2500L) return;

        Vector toTarget = targetPlayer.getLocation().toVector().subtract(zLoc.toVector());
        toTarget.setY(0.0);
        if (toTarget.lengthSquared() < 0.01) return;
        toTarget.normalize();

        // Check block directly in front of the zombie at torso and head height
        Block feetFront = zLoc.clone().add(toTarget.getX() * 0.85, 0.2, toTarget.getZ() * 0.85).getBlock();
        Block headFront = feetFront.getRelative(0, 1, 0);

        Block targetGlass = null;
        if (isThinGlassPane(headFront.getType())) {
            targetGlass = headFront;
        } else if (isThinGlassPane(feetFront.getType())) {
            targetGlass = feetFront;
        }

        if (targetGlass == null) return;
        if (zombieDirector.isInSafeOutpost(targetGlass.getLocation())) return;
        if (hasBarricadeDisplayNear(targetGlass.getLocation())) return;

        glassBreachCooldowns.put(zombie.getUniqueId(), now);
        zombie.swingMainHand();

        World world = targetGlass.getWorld();
        Location glassCenter = targetGlass.getLocation().add(0.5, 0.5, 0.5);
        BlockData glassData = targetGlass.getBlockData();

        targetGlass.setType(Material.AIR);

        // Also shatter the adjacent vertical pane so the zombie can climb through the window opening
        Block otherHalf = (targetGlass.equals(headFront)) ? feetFront : headFront;
        if (isThinGlassPane(otherHalf.getType()) && !hasBarricadeDisplayNear(otherHalf.getLocation())) {
            otherHalf.setType(Material.AIR);
        }

        world.playSound(glassCenter, Sound.BLOCK_GLASS_BREAK, 1.8f, 0.85f);
        world.spawnParticle(Particle.BLOCK, glassCenter, 28, 0.3, 0.35, 0.3, glassData);
        noiseBus.emitNoise(targetPlayer, glassCenter, 18.0);
        rallyPackAround(zombie, glassCenter, targetPlayer);
    }

    private boolean isThinGlassPane(Material mat) {
        return mat != null && mat.name().endsWith("GLASS_PANE");
    }

    private boolean hasBarricadeDisplayNear(Location loc) {
        World world = loc.getWorld();
        if (world == null) return false;
        for (Entity e : world.getNearbyEntities(loc.clone().add(0.5, 0.5, 0.5), 1.4, 1.8, 1.4)) {
            if (e instanceof BlockDisplay bd
                    && bd.getPersistentDataContainer().has(barricadeDisplayKey, PersistentDataType.STRING)) {
                return true;
            }
        }
        return false;
    }

    private void tickCorpseFeeding(Zombie zombie, long now) {
        Location zLoc = zombie.getLocation();
        World world = zLoc.getWorld();
        if (world == null) return;

        Location feedingSpot = findNearestDeathOrCorpseSpot(zLoc);
        if (feedingSpot == null) return;

        double distSq = zLoc.distanceSquared(feedingSpot);
        if (distSq > 36.0) return; // Only within 6 blocks

        if (distSq > 4.0) {
            zombie.getPathfinder().moveTo(feedingSpot, 0.85);
            return;
        }

        // Bow head toward the corpse/blood spot and emit eerie crunching/eating effects
        zombie.setRotation(zLoc.getYaw(), 52.0f);
        if (random.nextInt(100) < 40) {
            zombie.swingMainHand();
            world.playSound(zLoc, Sound.ENTITY_GENERIC_EAT, 0.9f, 0.65f + random.nextFloat() * 0.25f);
            Location particleLoc = feedingSpot.clone().add(0, 0.35, 0);
            world.spawnParticle(Particle.BLOCK, particleLoc, 8, 0.25, 0.15, 0.25,
                    Material.REDSTONE_BLOCK.createBlockData());
            world.spawnParticle(Particle.BLOCK, particleLoc, 4, 0.2, 0.15, 0.2,
                    Material.BONE_BLOCK.createBlockData());
        }
    }

    private Location findNearestDeathOrCorpseSpot(Location origin) {
        World world = origin.getWorld();
        if (world == null) return null;

        Location best = null;
        double bestDistSq = 36.0;

        for (DeathSpot spot : recentDeathSpots) {
            if (spot.location.getWorld() == null || !spot.location.getWorld().equals(world)) continue;
            double dSq = origin.distanceSquared(spot.location);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = spot.location;
            }
        }

        if (best != null) return best;

        // Also check for nearby reanimated/tagged corpses
        for (Entity nearby : world.getNearbyEntities(origin, 5.5, 2.5, 5.5)) {
            if (nearby instanceof Zombie corpse
                    && corpse.getPersistentDataContainer().has(corpseTagKey, PersistentDataType.STRING)) {
                double dSq = origin.distanceSquared(corpse.getLocation());
                if (dSq > 0.01 && dSq < bestDistSq) {
                    bestDistSq = dSq;
                    best = corpse.getLocation();
                }
            }
        }
        return best;
    }

    private void pruneDeathSpots(long now) {
        Iterator<DeathSpot> it = recentDeathSpots.iterator();
        while (it.hasNext()) {
            DeathSpot spot = it.next();
            if (now - spot.timestamp > 600_000L) {
                it.remove();
            }
        }
    }

    private boolean isValidSurvivalTarget(Player player) {
        if (player == null || !player.isOnline() || player.isDead()) return false;
        GameMode gm = player.getGameMode();
        return gm == GameMode.SURVIVAL || gm == GameMode.ADVENTURE;
    }
}
