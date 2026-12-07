package com.yunexal.zomboid.temperature;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.medical.MedicalManager;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Random;

public class TemperatureManager extends BukkitRunnable {

    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final NoiseBus noiseBus;
    private final Random random = new Random();
    private int tickCount = 0;

    public TemperatureManager(ZomboidConfig cfg, StateManager stateManager, NoiseBus noiseBus) {
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.noiseBus = noiseBus;
    }

    @Override
    public void run() {
        if (!cfg.tempEnabled) return;
        tickCount++;

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead() || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
                    || player.getWorld().getName().equals(cfg.spawnWorldName)) {
                continue;
            }

            PlayerSurvivalState st = stateManager.get(player);
            Location loc = player.getLocation();
            World world = loc.getWorld();
            if (world == null) continue;

            double targetTemp = 60.0;
            long time = world.getTime();
            boolean isNight = time >= 13000L && time <= 23000L;
            if (isNight) targetTemp -= 18.0;

            double biomeTemp = loc.getBlock().getTemperature();
            if (biomeTemp <= 0.2) targetTemp -= 20.0;
            else if (biomeTemp >= 1.1) targetTemp += 15.0;

            boolean exposedToSky = world.getHighestBlockYAt(loc) <= loc.getBlockY();
            if (world.hasStorm() && exposedToSky) {
                targetTemp -= 22.0; // Getting soaked in rain
            }
            if (player.isInWater()) {
                targetTemp -= 28.0;
            }
            if (!exposedToSky) {
                targetTemp += 10.0; // Indoor shelter bonus
            }

            // Leather warmth armor + torches + lit campfires
            int leatherPieces = countLeatherPieces(player);
            targetTemp += leatherPieces * (cfg.warmthLeatherPerPiece * 32.0);

            ItemStack main = player.getInventory().getItemInMainHand();
            ItemStack off = player.getInventory().getItemInOffHand();
            if (isTorch(main) || isTorch(off)) {
                targetTemp += 12.0;
            }

            if (MedicalManager.isNearLitCampfire(loc, cfg.warmthCampfireRadius)) {
                targetTemp += 35.0;
            }

            targetTemp = Math.max(0.0, Math.min(100.0, targetTemp));
            // Smooth thermal inertia
            st.temperature += (targetTemp - st.temperature) * 0.08;
            st.temperature = Math.max(0.0, Math.min(100.0, st.temperature));

            if (st.temperature <= cfg.coldThreshold) {
                player.setFreezeTicks(Math.min(120, player.getFreezeTicks() + 18));
                if (tickCount % 15 == 0 && random.nextInt(100) < 40) {
                    player.playSound(loc, Sound.ENTITY_PLAYER_HURT_FREEZE, 0.3f, 1.3f);
                    st.pushToast(Component.text("Ви тремтите від холоду — знайдіть вогнище або дах!", NamedTextColor.AQUA), 2500L);
                    noiseBus.emitNoise(player, loc, 10.0);
                }
                if (st.temperature <= cfg.criticalColdThreshold && tickCount % 6 == 0) {
                    player.setExhaustion(player.getExhaustion() + 0.6f);
                }
            }
        }
    }

    private int countLeatherPieces(Player player) {
        int c = 0;
        for (ItemStack armor : player.getInventory().getArmorContents()) {
            if (armor != null && armor.getType().name().startsWith("LEATHER_")) {
                c++;
            }
        }
        return c;
    }

    private boolean isTorch(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        Material m = item.getType();
        return m == Material.TORCH || m == Material.SOUL_TORCH || m == Material.LANTERN || m == Material.SOUL_LANTERN;
    }
}
