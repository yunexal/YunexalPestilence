package com.yunexal.zomboid.ui;

import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

public class HudManager extends BukkitRunnable {

    private final StateManager stateManager;

    public HudManager(StateManager stateManager) {
        this.stateManager = stateManager;
    }

    @Override
    public void run() {
        long now = System.currentTimeMillis();

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead() || player.getGameMode() == GameMode.SPECTATOR) continue;
            PlayerSurvivalState st = stateManager.get(player);
            if (!st.hudEnabled) continue;

            if (st.priorityToast != null && st.priorityToastUntil > now) {
                player.sendActionBar(st.priorityToast);
                continue;
            }

            Component bar = Component.text("Спрага: ", NamedTextColor.AQUA)
                    .append(Component.text((int) st.thirst + "%", st.thirst <= 20 ? NamedTextColor.RED : NamedTextColor.WHITE))
                    .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                    .append(Component.text("Сили: ", NamedTextColor.GREEN))
                    .append(Component.text((int) st.stamina + "%", st.stamina <= 20 ? NamedTextColor.RED : NamedTextColor.WHITE))
                    .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                    .append(Component.text("Тепло: ", NamedTextColor.GOLD))
                    .append(Component.text((int) st.temperature + "%",
                            st.temperature <= 25 ? NamedTextColor.AQUA : NamedTextColor.YELLOW))
                    .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                    .append(Component.text(String.format("%.1f/%.0fкг", st.carryWeightKg, st.maxWeightKg),
                            st.carryWeightKg > st.maxWeightKg ? NamedTextColor.RED : NamedTextColor.GRAY));

            double noise = st.getActiveNoiseRadius();
            if (noise > 0.5) {
                NamedTextColor nColor = noise >= 25.0 ? NamedTextColor.RED : (noise >= 15.0 ? NamedTextColor.YELLOW : NamedTextColor.GREEN);
                bar = bar.append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                        .append(Component.text("Шум: " + (int) noise + "м", nColor));
            } else if (player.isSneaking()) {
                bar = bar.append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                        .append(Component.text("ТИХО", NamedTextColor.GREEN));
            }

            if (st.bleeding) {
                bar = bar.append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                        .append(Component.text("КРОВОТЕЧА", NamedTextColor.RED));
            }
            if (st.fracture) {
                bar = bar.append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                        .append(Component.text(st.splintRecoverySeconds > 0 ? "ШИНА" : "ПЕРЕЛОМ", NamedTextColor.GOLD));
            }
            if (st.plagueStage > 0) {
                bar = bar.append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                        .append(Component.text("ЧУМА " + st.plagueStage + "/4", NamedTextColor.DARK_RED));
            }
            if (st.combatTagUntil > now) {
                long left = Math.max(1, (st.combatTagUntil - now) / 1000L);
                bar = bar.append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                        .append(Component.text("БІЙ " + left + "с", NamedTextColor.RED));
            }

            player.sendActionBar(bar);
        }
    }
}
