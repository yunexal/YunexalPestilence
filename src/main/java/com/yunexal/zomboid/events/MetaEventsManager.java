package com.yunexal.zomboid.events;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.world.LootChestManager;
import com.yunexal.zomboid.zombies.ZombieArchetype;
import com.yunexal.zomboid.zombies.ZombieDirector;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class MetaEventsManager extends BukkitRunnable {

    private final ZomboidConfig cfg;
    private final NoiseBus noiseBus;
    private final ZombieDirector zombieDirector;
    private final LootChestManager lootChestManager;
    private final Random random = new Random();
    private int ticksUntilNextEvent;
    private long lastCheckedDay = -1L;

    public MetaEventsManager(ZomboidConfig cfg, NoiseBus noiseBus, ZombieDirector zombieDirector, LootChestManager lootChestManager) {
        this.cfg = cfg;
        this.noiseBus = noiseBus;
        this.zombieDirector = zombieDirector;
        this.lootChestManager = lootChestManager;
        resetTimer();
    }

    private void resetTimer() {
        int minTicks = cfg.eventMinMinutes * 1200;
        int span = Math.max(1200, (cfg.eventMaxMinutes - cfg.eventMinMinutes) * 1200);
        this.ticksUntilNextEvent = minTicks + random.nextInt(span);
    }

    @Override
    public void run() {
        checkBloodMoonSchedule();

        ticksUntilNextEvent -= 40;
        if (ticksUntilNextEvent > 0) return;

        resetTimer();
        triggerRandomMetaEvent();
    }

    private void checkBloodMoonSchedule() {
        World w = Bukkit.getWorld(cfg.worldName);
        if (w == null) return;

        long day = Math.floorDiv(w.getFullTime(), 24000L);
        long timeOfDay = w.getTime();
        boolean isBloodNight = (day > 0 && day % cfg.bloodMoonIntervalDays == 0) && (timeOfDay >= 13000L && timeOfDay <= 23000L);

        if (isBloodNight && !zombieDirector.isBloodMoonActive()) {
            zombieDirector.setBloodMoonActive(true);
            Bukkit.broadcast(Component.text("[Кривава Ніч] ", NamedTextColor.DARK_RED)
                    .append(Component.text("Багряний місяць піднявся над землями! Скажені мерці вийшли на полювання!", NamedTextColor.RED)));
            for (Player p : w.getPlayers()) {
                p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.8f, 0.6f);
            }
        } else if (!isBloodNight && zombieDirector.isBloodMoonActive()) {
            zombieDirector.setBloodMoonActive(false);
            if (day != lastCheckedDay) {
                lastCheckedDay = day;
                Bukkit.broadcast(Component.text("[Світанок] ", NamedTextColor.GOLD)
                        .append(Component.text("Кривава ніч відступила перед першими променями.", NamedTextColor.GRAY)));
            }
        }
    }

    public void triggerRandomMetaEvent() {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (players.isEmpty()) return;

        Player target = players.get(random.nextInt(players.size()));
        Location origin = target.getLocation();
        World world = origin.getWorld();
        if (world == null) return;

        boolean allowCaravan = players.size() >= cfg.caravanMinPlayers;
        int roll = random.nextInt(allowCaravan ? 4 : 3);
        switch (roll) {
            case 0 -> triggerChurchBellEvent(world, origin);
            case 1 -> triggerStampedeEvent(world, origin);
            case 2 -> triggerLightningBlazeEvent(world, origin);
            case 3 -> triggerOverturnedCaravanEvent(world, origin);
        }
    }

    private void triggerChurchBellEvent(World world, Location center) {
        Bukkit.broadcast(Component.text("[Набат] ", NamedTextColor.DARK_RED)
                .append(Component.text("Іржавий дзвін старої ратуші розгойдався від бурі... Гул котиться низинами!", NamedTextColor.GRAY)));

        for (Player p : world.getPlayers()) {
            p.playSound(p.getLocation(), Sound.BLOCK_BELL_RESONATE, 1.8f, 0.5f);
        }

        double angle = random.nextDouble() * 2 * Math.PI;
        Location spawnBase = center.clone().add(Math.cos(angle) * 35, 0, Math.sin(angle) * 35);
        int count = 8 + random.nextInt(6);
        for (int i = 0; i < count; i++) {
            Location loc = spawnBase.clone().add(random.nextInt(10) - 5, 0, random.nextInt(10) - 5);
            loc.setY(world.getHighestBlockYAt(loc) + 1);
            if (!zombieDirector.isInSafeOutpost(loc)) {
                Zombie z = zombieDirector.spawnArchetype(loc, i % 4 == 0 ? ZombieArchetype.RUNNER : ZombieArchetype.SHAMBLER);
                z.getPathfinder().moveTo(center, 1.25);
            }
        }
        noiseBus.emitNoise(null, center, 60.0);
    }

    private void triggerStampedeEvent(World world, Location center) {
        Bukkit.broadcast(Component.text("[Тривога] ", NamedTextColor.GOLD)
                .append(Component.text("Злякана худоба з дзвіночками мчить чагарником, тягнучи за собою натовп мерців!", NamedTextColor.GRAY)));

        for (Player p : world.getPlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_HORSE_GALLOP, 1.5f, 0.9f);
        }

        double angle = random.nextDouble() * 2 * Math.PI;
        Location spawnBase = center.clone().add(Math.cos(angle) * 32, 0, Math.sin(angle) * 32);
        for (int i = 0; i < 8; i++) {
            Location loc = spawnBase.clone().add(random.nextInt(8) - 4, 0, random.nextInt(8) - 4);
            loc.setY(world.getHighestBlockYAt(loc) + 1);
            if (!zombieDirector.isInSafeOutpost(loc)) {
                Zombie z = zombieDirector.spawnArchetype(loc, i == 0 ? ZombieArchetype.SCREAMER : ZombieArchetype.SHAMBLER);
                z.getPathfinder().moveTo(center, 1.2);
            }
        }
    }

    private void triggerLightningBlazeEvent(World world, Location center) {
        Bukkit.broadcast(Component.text("[Гроза] ", NamedTextColor.YELLOW)
                .append(Component.text("Блискавка вдарила у стару дзвіницю! Усі заражені в околиці збігаються на гуркіт.", NamedTextColor.GRAY)));

        Location strikeLoc = center.clone().add(random.nextInt(30) - 15, 0, random.nextInt(30) - 15);
        strikeLoc.setY(world.getHighestBlockYAt(strikeLoc));
        world.strikeLightningEffect(strikeLoc);

        for (Player p : world.getPlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.8f, 0.8f);
        }
        noiseBus.emitNoise(null, strikeLoc, 55.0);
    }

    public void triggerOverturnedCaravanEvent(World world, Location around) {
        double angle = random.nextDouble() * 2 * Math.PI;
        double dist = 90 + random.nextInt(90);
        int x = (int) Math.max(-cfg.borderDiameter / 2 + 40, Math.min(cfg.borderDiameter / 2 - 40, around.getX() + Math.cos(angle) * dist));
        int z = (int) Math.max(-cfg.borderDiameter / 2 + 40, Math.min(cfg.borderDiameter / 2 - 40, around.getZ() + Math.sin(angle) * dist));
        int y = world.getHighestBlockYAt(x, z) + 1;
        Location spot = new Location(world, x, y, z);

        // Build small wrecked medieval cart + caravan chest + smoke signal
        Block chestBlock = world.getBlockAt(x, y, z);
        chestBlock.setType(Material.CHEST);
        if (chestBlock.getState() instanceof Chest c) {
            lootChestManager.fillInventory(c.getBlockInventory(), LootChestManager.LootProfile.CARAVAN);
        }
        world.getBlockAt(x + 1, y, z).setType(Material.DARK_OAK_PLANKS);
        world.getBlockAt(x - 1, y, z).setType(Material.OAK_LOG);
        world.getBlockAt(x, y, z + 1).setType(Material.HAY_BLOCK);
        world.getBlockAt(x + 1, y, z - 1).setType(Material.CAMPFIRE);

        world.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, spot.clone().add(1.5, 1.5, -0.5), 25, 0.2, 4.0, 0.2, 0.01);

        // Guards
        zombieDirector.spawnArchetype(spot.clone().add(2, 0, 2), ZombieArchetype.ARMORED);
        zombieDirector.spawnArchetype(spot.clone().add(-2, 0, -2), ZombieArchetype.ARMORED);
        zombieDirector.spawnArchetype(spot.clone().add(3, 0, -1), ZombieArchetype.SCREAMER);
        zombieDirector.spawnArchetype(spot.clone().add(-3, 0, 2), ZombieArchetype.BLOATER);

        Bukkit.broadcast(Component.text("[Обоз Ордену] ", NamedTextColor.GOLD)
                .append(Component.text("Близько координат ", NamedTextColor.GRAY))
                .append(Component.text("X: " + x + " Z: " + z, NamedTextColor.YELLOW))
                .append(Component.text(" помічено дим перекинутого обозу з цінним припасом! Остерігайтесь варти.", NamedTextColor.GRAY)));
    }
}
