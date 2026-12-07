package com.yunexal.zomboid.config;

import org.bukkit.configuration.file.FileConfiguration;

public final class ZomboidConfig {

    public final String worldName;
    public final String spawnWorldName;
    public final double borderDiameter;
    public final double borderCenterX;
    public final double borderCenterZ;
    public final int safeOutpostRadius;
    public final boolean autoGeneratePoisOnBoot;
    public final long poiSeedSalt;
    public final int townCount;
    public final int hamletCount;
    public final int roadPoisCount;
    public final int rtpMinRadius;
    public final int rtpMaxRadius;
    public final int rtpCooldownSeconds;
    public final int spawnWarmupSeconds;

    public final boolean strictVoiceRequired;
    public final double voiceWhisperNoise;
    public final double voiceNormalNoise;
    public final double voiceShoutNoise;
    public final double textChatRadius;
    public final double textShoutRadius;
    public final double textWhisperRadius;

    public final double armorWalkBase;
    public final double armorWalkPerPiece;
    public final double armorSprintBase;
    public final double armorSprintPerPiece;
    public final int creakChancePercent;
    public final double creakRadius;
    public final double glassBreakRadius;
    public final double chopWoodRadius;
    public final double bowShootRadius;
    public final double decoyStoneRadius;
    public final double decoyBottleRadius;

    public final boolean naturalRegenEnabled;
    public final int naturalRegenIntervalSec;
    public final int campfireRegenIntervalSec;
    public final double campfireHealRadius;
    public final int minFoodForRegen;
    public final double minThirstForRegen;
    public final int scratchChancePercent;
    public final int lacerationChancePercent;
    public final int deepBiteBaseChancePercent;
    public final int deepBiteLowHpBonusPercent;
    public final double fallFractureDamage;
    public final int splintRecoverySeconds;
    public final int plagueStage1Sec;
    public final int plagueStage2Sec;
    public final int plagueStage3Sec;

    public final double thirstBaseDrain;
    public final double thirstSprintBonus;
    public final double thirstHeavyArmorBonus;
    public final double boiledWaterRestore;
    public final double rawWaterRestore;
    public final double herbalTeaRestore;

    public final boolean tempEnabled;
    public final double coldThreshold;
    public final double criticalColdThreshold;
    public final double warmthLeatherPerPiece;
    public final double warmthCampfireRadius;

    public final boolean blockNonThematicMobs;
    public final boolean zombieSunburnDisabled;
    public final double stealthSneakMaxSight;
    public final int stealthLightThreshold;
    public final double normalSightRange;
    public final double screamerAlertRadius;
    public final double bloaterCloudRadius;

    public final int barricadeMaxPlanks;
    public final int barricadeHpPerPlank;
    public final int barricadePlayerAxeDamage;
    public final int barricadePlayerHandDamage;
    public final double barricadeRaidNoiseRadius;
    public final int barricadeZombieHitDamage;

    public final long lootRespawnSeconds;
    public final double lootNoPlayerRadius;

    public final int combatTagSeconds;
    public final boolean killOnCombatLog;

    public final int eventMinMinutes;
    public final int eventMaxMinutes;
    public final int caravanMinPlayers;
    public final int bloodMoonIntervalDays;

    public ZomboidConfig(FileConfiguration c) {
        this.worldName = c.getString("world.name", "world");
        this.spawnWorldName = c.getString("world.spawn-world", "world_spawn");
        this.borderDiameter = c.getDouble("world.border-diameter", 5000.0);
        this.borderCenterX = c.getDouble("world.border-center-x", 0.0);
        this.borderCenterZ = c.getDouble("world.border-center-z", 0.0);
        this.safeOutpostRadius = c.getInt("world.safe-outpost-radius", 18);
        this.autoGeneratePoisOnBoot = c.getBoolean("world.auto-generate-pois-on-boot", true);
        this.poiSeedSalt = c.getLong("world.poi-seed-salt", 774921L);
        this.townCount = c.getInt("world.town-count", 4);
        this.hamletCount = c.getInt("world.hamlet-count", 10);
        this.roadPoisCount = c.getInt("world.road-pois-count", 12);
        this.rtpMinRadius = c.getInt("rtp.min-radius", 350);
        this.rtpMaxRadius = c.getInt("rtp.max-radius", 2100);
        this.rtpCooldownSeconds = c.getInt("rtp.cooldown-seconds", 90);
        this.spawnWarmupSeconds = c.getInt("rtp.spawn-warmup-seconds", 8);

        this.strictVoiceRequired = c.getBoolean("voicechat.strict-kick-or-freeze", false);
        this.voiceWhisperNoise = c.getDouble("voicechat.whisper-noise-radius", 6.0);
        this.voiceNormalNoise = c.getDouble("voicechat.normal-noise-radius", 19.0);
        this.voiceShoutNoise = c.getDouble("voicechat.shout-noise-radius", 35.0);
        this.textChatRadius = c.getDouble("voicechat.text-chat-radius", 22.0);
        this.textShoutRadius = c.getDouble("voicechat.text-shout-radius", 48.0);
        this.textWhisperRadius = c.getDouble("voicechat.text-whisper-radius", 6.0);

        this.armorWalkBase = c.getDouble("acoustics.heavy-armor-walk-base", 5.0);
        this.armorWalkPerPiece = c.getDouble("acoustics.heavy-armor-walk-per-piece", 2.0);
        this.armorSprintBase = c.getDouble("acoustics.heavy-armor-sprint-base", 10.0);
        this.armorSprintPerPiece = c.getDouble("acoustics.heavy-armor-sprint-per-piece", 4.5);
        this.creakChancePercent = c.getInt("acoustics.creak-chance-percent", 18);
        this.creakRadius = c.getDouble("acoustics.creak-radius", 10.0);
        this.glassBreakRadius = c.getDouble("acoustics.glass-break-radius", 38.0);
        this.chopWoodRadius = c.getDouble("acoustics.chop-wood-radius", 24.0);
        this.bowShootRadius = c.getDouble("acoustics.bow-shoot-radius", 24.0);
        this.decoyStoneRadius = c.getDouble("acoustics.decoy-stone-radius", 30.0);
        this.decoyBottleRadius = c.getDouble("acoustics.decoy-bottle-radius", 35.0);

        this.naturalRegenEnabled = c.getBoolean("medical.natural-regen-enabled", true);
        this.naturalRegenIntervalSec = c.getInt("medical.natural-regen-interval-seconds", 20);
        this.campfireRegenIntervalSec = c.getInt("medical.campfire-regen-interval-seconds", 6);
        this.campfireHealRadius = c.getDouble("medical.campfire-heal-radius", 5.0);
        this.minFoodForRegen = c.getInt("medical.min-food-for-regen", 14);
        this.minThirstForRegen = c.getDouble("medical.min-thirst-for-regen", 25.0);
        this.scratchChancePercent = c.getInt("medical.scratch-chance-percent", 25);
        this.lacerationChancePercent = c.getInt("medical.laceration-chance-percent", 12);
        this.deepBiteBaseChancePercent = c.getInt("medical.deep-bite-base-chance-percent", 14);
        this.deepBiteLowHpBonusPercent = c.getInt("medical.deep-bite-low-hp-bonus-percent", 18);
        this.fallFractureDamage = c.getDouble("medical.fall-fracture-damage", 7.0);
        this.splintRecoverySeconds = c.getInt("medical.splint-recovery-seconds", 90);
        this.plagueStage1Sec = c.getInt("medical.plague-stage1-seconds", 180);
        this.plagueStage2Sec = c.getInt("medical.plague-stage2-seconds", 120);
        this.plagueStage3Sec = c.getInt("medical.plague-stage3-seconds", 90);

        this.thirstBaseDrain = c.getDouble("thirst.base-drain-per-second", 0.06);
        this.thirstSprintBonus = c.getDouble("thirst.sprint-drain-bonus", 0.10);
        this.thirstHeavyArmorBonus = c.getDouble("thirst.heavy-armor-drain-bonus", 0.04);
        this.boiledWaterRestore = c.getDouble("thirst.boiled-water-restore", 45.0);
        this.rawWaterRestore = c.getDouble("thirst.raw-water-restore", 20.0);
        this.herbalTeaRestore = c.getDouble("thirst.herbal-tea-restore", 30.0);

        this.tempEnabled = c.getBoolean("temperature.enabled", true);
        this.coldThreshold = c.getDouble("temperature.cold-threshold", 25.0);
        this.criticalColdThreshold = c.getDouble("temperature.critical-cold-threshold", 8.0);
        this.warmthLeatherPerPiece = c.getDouble("temperature.warmth-leather-per-piece", 0.25);
        this.warmthCampfireRadius = c.getDouble("temperature.warmth-campfire-radius", 6.0);

        this.blockNonThematicMobs = c.getBoolean("zombies.block-non-thematic-mobs", true);
        this.zombieSunburnDisabled = c.getBoolean("zombies.sunburn-disabled", true);
        this.stealthSneakMaxSight = c.getDouble("zombies.stealth-sneak-max-sight", 7.5);
        this.stealthLightThreshold = c.getInt("zombies.stealth-light-threshold", 6);
        this.normalSightRange = c.getDouble("zombies.normal-sight-range", 24.0);
        this.screamerAlertRadius = c.getDouble("zombies.screamer-alert-radius", 44.0);
        this.bloaterCloudRadius = c.getDouble("zombies.bloater-cloud-radius", 3.8);

        this.barricadeMaxPlanks = c.getInt("barricades.max-planks", 4);
        this.barricadeHpPerPlank = c.getInt("barricades.hp-per-plank", 25);
        this.barricadePlayerAxeDamage = c.getInt("barricades.player-axe-damage", 25);
        this.barricadePlayerHandDamage = c.getInt("barricades.player-hand-damage", 8);
        this.barricadeRaidNoiseRadius = c.getDouble("barricades.raid-noise-radius", 32.0);
        this.barricadeZombieHitDamage = c.getInt("barricades.zombie-hit-damage", 6);

        this.lootRespawnSeconds = c.getLong("loot.respawn-seconds", 2700L);
        this.lootNoPlayerRadius = c.getDouble("loot.no-player-radius", 40.0);

        this.combatTagSeconds = c.getInt("combat.tag-seconds", 15);
        this.killOnCombatLog = c.getBoolean("combat.kill-on-combat-log", true);

        this.eventMinMinutes = c.getInt("events.min-interval-minutes", 25);
        this.eventMaxMinutes = c.getInt("events.max-interval-minutes", 42);
        this.caravanMinPlayers = c.getInt("events.caravan-min-players", 2);
        this.bloodMoonIntervalDays = c.getInt("events.blood-moon-interval-days", 5);
    }
}
