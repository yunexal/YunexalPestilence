package com.yunexal.zomboid.ui;

import com.yunexal.zomboid.squad.SquadManager;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

public class ZomboidPlaceholderExpansion extends PlaceholderExpansion {

    private final StateManager stateManager;
    private final SquadManager squadManager;
    private final String version;

    public ZomboidPlaceholderExpansion(StateManager stateManager, SquadManager squadManager, String version) {
        this.stateManager = stateManager;
        this.squadManager = squadManager;
        this.version = version;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "zomboid";
    }

    @Override
    public @NotNull String getAuthor() {
        return "Yunexal Team";
    }

    @Override
    public @NotNull String getVersion() {
        return version;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onPlaceholderRequest(Player player, @NotNull String params) {
        if (player == null) return "";
        PlayerSurvivalState st = stateManager.get(player);

        return switch (params.toLowerCase()) {
            case "thirst" -> (int) Math.round(st.thirst) + "%";
            case "temp", "temperature" -> (int) Math.round(st.temperature) + "%";
            case "noise" -> {
                double n = st.getActiveNoiseRadius();
                yield n > 0.5 ? ((int) Math.round(n) + "м") : "Тихо";
            }
            case "bleeding" -> st.bleeding ? (st.bleedingSeverity >= 2 ? "Тяжка" : "Кровить") : "Ні";
            case "fracture" -> st.fracture ? (st.splintRecoverySeconds > 0 ? "Шина" : "Перелом") : "Цілі";
            case "plague", "plague_stage" -> st.plagueStage == 0 ? "Чиста" : ("Фаза " + st.plagueStage + "/4");
            case "panic" -> st.panicLevel + "%";
            case "days", "days_survived" -> String.valueOf(st.daysSurvived);
            case "kills", "zombies_killed" -> String.valueOf(st.zombiesKilled);
            case "stamina" -> (int) Math.round(st.stamina) + "%";
            case "fatigue" -> (int) Math.round(st.fatigue) + "%";
            case "weight" -> String.format("%.1f/%.0fкг", st.carryWeightKg, st.maxWeightKg);
            case "blood" -> (int) Math.round(st.bloodContamination) + "%";
            case "profession" -> st.professionId;
            case "district" -> (st.currentDistrict == null || st.currentDistrict.isEmpty()) ? "Карантин" : st.currentDistrict;
            case "squad" -> squadManager != null ? squadManager.getSquadName(player.getUniqueId()) : "Одинак";
            case "combat" -> st.combatTagUntil > System.currentTimeMillis()
                    ? ((st.combatTagUntil - System.currentTimeMillis()) / 1000L + 1) + "с" : "Спокій";
            default -> null;
        };
    }
}
