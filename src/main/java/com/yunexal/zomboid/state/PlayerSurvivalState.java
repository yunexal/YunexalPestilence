package com.yunexal.zomboid.state;

import net.kyori.adventure.text.Component;

import java.util.Arrays;
import java.util.UUID;

public class PlayerSurvivalState {

    public static final int LIMB_HEAD = 0;
    public static final int LIMB_TORSO = 1;
    public static final int LIMB_LEFT_ARM = 2;
    public static final int LIMB_RIGHT_ARM = 3;
    public static final int LIMB_LEFT_LEG = 4;
    public static final int LIMB_RIGHT_LEG = 5;

    public static final int WOUND_NONE = 0;
    public static final int WOUND_SCRATCH = 1;
    public static final int WOUND_LACERATION = 2;
    public static final int WOUND_FRACTURE = 3;
    public static final int WOUND_BITE = 4;
    public static final int WOUND_BURN = 5;

    public static final int SKILL_BLADES = 0;
    public static final int SKILL_BLUNT = 1;
    public static final int SKILL_ARCHERY = 2;
    public static final int SKILL_ATHLETICS = 3;
    public static final int SKILL_STEALTH = 4;
    public static final int SKILL_MEDICINE = 5;
    public static final int SKILL_CARPENTRY = 6;
    public static final int SKILL_SMITHING = 7;

    public final UUID uuid;

    public double thirst = 100.0;
    public double temperature = 60.0; // 0 = freezing, 50-75 = comfortable, 100 = warm

    public boolean bleeding = false;
    public int bleedingSeverity = 0; // 0 = none, 1 = scratch, 2 = laceration
    public int bleedingTimer = 0;
    public int dirtyBandageTimer = 0; // > 0 when wearing an unsterilized dirty bandage

    public boolean fracture = false;
    public int splintRecoverySeconds = 0;

    public int plagueStage = 0; // 0 = clean, 1 = incubation, 2 = fever, 3 = hallucinations, 4 = agony
    public int plagueTimer = 0;
    public int pendingInfectionRisk = 0; // percentage chance rolled after 30s if not disinfected
    public int woundInfectionDelay = 0;

    public int panicLevel = 0;
    public int regenTickCounter = 0;

    // 6-Zone Localized Anatomy (Head, Torso, L-Arm, R-Arm, L-Leg, R-Leg)
    public final double[] limbHealth = {100.0, 100.0, 100.0, 100.0, 100.0, 100.0};
    public final int[] limbWound = {0, 0, 0, 0, 0, 0};
    public final boolean[] limbBandaged = {false, false, false, false, false, false};
    public final boolean[] limbStitched = {false, false, false, false, false, false};
    public final boolean[] limbSplinted = {false, false, false, false, false, false};
    public int painkillerSeconds = 0;

    // Physiology, Stamina, Weight, Fatigue, Hygiene & Nutrition
    public double stamina = 100.0;
    public double fatigue = 0.0; // 0 = rested, 100 = exhausted
    public double carryWeightKg = 0.0;
    public double maxWeightKg = 26.0;
    public double bloodContamination = 0.0; // 0..100% zombie blood on clothes/hands
    public double calories = 2000.0; // 0..3200 kcal
    public int foodPoisoningSeconds = 0;

    // RPG Profession & 8 Skills
    public String professionId = "VAGRANT";
    public final int[] skillLevels = {1, 1, 1, 1, 1, 1, 1, 1};
    public final double[] skillXp = {0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0};

    // Kingdom Exploration & Stats
    public String currentDistrict = "";
    public int buildingsSearched = 0;
    public int loreScrollsRead = 0;
    public int daysSurvived = 0;
    public long lastWorldDay = -1L;
    public int zombiesKilled = 0;
    public boolean starterGiven = false;
    public boolean hudEnabled = true;

    public long combatTagUntil = 0L;

    // Runtime-only HUD & noise telemetry
    public volatile double recentNoiseRadius = 0.0;
    public volatile long lastNoiseAt = 0L;
    public Component priorityToast = null;
    public long priorityToastUntil = 0L;

    public PlayerSurvivalState(UUID uuid) {
        this.uuid = uuid;
    }

    public void resetOnDeath() {
        this.thirst = 100.0;
        this.temperature = 60.0;
        this.bleeding = false;
        this.bleedingSeverity = 0;
        this.bleedingTimer = 0;
        this.dirtyBandageTimer = 0;
        this.fracture = false;
        this.splintRecoverySeconds = 0;
        this.plagueStage = 0;
        this.plagueTimer = 0;
        this.pendingInfectionRisk = 0;
        this.woundInfectionDelay = 0;
        this.panicLevel = 0;
        this.regenTickCounter = 0;
        Arrays.fill(this.limbHealth, 100.0);
        Arrays.fill(this.limbWound, WOUND_NONE);
        Arrays.fill(this.limbBandaged, false);
        Arrays.fill(this.limbStitched, false);
        Arrays.fill(this.limbSplinted, false);
        this.painkillerSeconds = 0;
        this.stamina = 100.0;
        this.fatigue = 0.0;
        this.bloodContamination = 0.0;
        this.calories = 2000.0;
        this.foodPoisoningSeconds = 0;
        this.daysSurvived = 0;
        this.combatTagUntil = 0L;
        this.recentNoiseRadius = 0.0;
        this.priorityToast = null;
        this.priorityToastUntil = 0L;
    }

    public void syncAggregateConditions() {
        boolean anyBleed = false;
        int maxSev = 0;
        boolean anyFrac = false;
        for (int i = 0; i < 6; i++) {
            int w = limbWound[i];
            if ((w == WOUND_SCRATCH || w == WOUND_LACERATION || w == WOUND_BITE) && !limbBandaged[i] && !limbStitched[i]) {
                anyBleed = true;
                maxSev = Math.max(maxSev, w == WOUND_LACERATION || w == WOUND_BITE ? 2 : 1);
            }
            if (w == WOUND_FRACTURE && !limbSplinted[i]) {
                anyFrac = true;
            }
        }
        this.bleeding = anyBleed;
        this.bleedingSeverity = maxSev;
        if (anyFrac) {
            this.fracture = true;
        }
    }

    public boolean isInDangerOrCombat() {
        long now = System.currentTimeMillis();
        return combatTagUntil > now || bleeding || plagueStage >= 2;
    }

    public void recordNoise(double radius) {
        long now = System.currentTimeMillis();
        if (now - lastNoiseAt > 2500L || radius >= recentNoiseRadius) {
            recentNoiseRadius = radius;
        } else {
            recentNoiseRadius = Math.max(recentNoiseRadius, radius);
        }
        lastNoiseAt = now;
    }

    public double getActiveNoiseRadius() {
        if (System.currentTimeMillis() - lastNoiseAt > 3000L) {
            recentNoiseRadius = 0.0;
        }
        return recentNoiseRadius;
    }

    public void pushToast(Component msg, long durationMs) {
        this.priorityToast = msg;
        this.priorityToastUntil = System.currentTimeMillis() + durationMs;
    }
}
