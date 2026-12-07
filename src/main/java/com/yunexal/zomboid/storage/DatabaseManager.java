package com.yunexal.zomboid.storage;

import com.yunexal.zomboid.state.PlayerSurvivalState;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public class DatabaseManager {

    private final File dbFile;
    private final Logger logger;
    private Connection connection;

    public DatabaseManager(File dataFolder, Logger logger) {
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }
        this.dbFile = new File(dataFolder, "zomboid.db");
        this.logger = logger;
    }

    public void init() {
        try {
            Class.forName("org.sqlite.JDBC");
            this.connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL;");
                st.execute("PRAGMA synchronous=NORMAL;");
                st.execute("""
                    CREATE TABLE IF NOT EXISTS player_states (
                        uuid TEXT PRIMARY KEY,
                        thirst REAL NOT NULL,
                        temperature REAL NOT NULL,
                        bleeding INTEGER NOT NULL,
                        bleeding_severity INTEGER NOT NULL,
                        bleeding_timer INTEGER NOT NULL,
                        dirty_bandage_timer INTEGER NOT NULL,
                        fracture INTEGER NOT NULL,
                        splint_recovery INTEGER NOT NULL,
                        plague_stage INTEGER NOT NULL,
                        plague_timer INTEGER NOT NULL,
                        pending_infection_risk INTEGER NOT NULL,
                        wound_infection_delay INTEGER NOT NULL,
                        panic_level INTEGER NOT NULL,
                        days_survived INTEGER NOT NULL,
                        last_world_day INTEGER NOT NULL,
                        zombies_killed INTEGER NOT NULL,
                        starter_given INTEGER NOT NULL,
                        hud_enabled INTEGER NOT NULL
                    );
                """);
                st.execute("""
                    CREATE TABLE IF NOT EXISTS corpse_zombies (
                        mob_uuid TEXT PRIMARY KEY,
                        owner_uuid TEXT NOT NULL,
                        owner_name TEXT NOT NULL,
                        world TEXT NOT NULL,
                        x REAL NOT NULL,
                        y REAL NOT NULL,
                        z REAL NOT NULL,
                        inventory_b64 TEXT NOT NULL,
                        created_at INTEGER NOT NULL
                    );
                """);
                st.execute("""
                    CREATE TABLE IF NOT EXISTS barricades (
                        block_key TEXT PRIMARY KEY,
                        world TEXT NOT NULL,
                        x INTEGER NOT NULL,
                        y INTEGER NOT NULL,
                        z INTEGER NOT NULL,
                        planks INTEGER NOT NULL,
                        hp INTEGER NOT NULL,
                        owner_uuid TEXT
                    );
                """);
                st.execute("""
                    CREATE TABLE IF NOT EXISTS loot_containers (
                        block_key TEXT PRIMARY KEY,
                        world TEXT NOT NULL,
                        x INTEGER NOT NULL,
                        y INTEGER NOT NULL,
                        z INTEGER NOT NULL,
                        profile TEXT NOT NULL,
                        last_looted_at INTEGER NOT NULL
                    );
                """);
                st.execute("""
                    CREATE TABLE IF NOT EXISTS generated_pois (
                        poi_key TEXT PRIMARY KEY,
                        poi_type TEXT NOT NULL,
                        world TEXT NOT NULL,
                        x INTEGER NOT NULL,
                        y INTEGER NOT NULL,
                        z INTEGER NOT NULL,
                        radius INTEGER NOT NULL
                    );
                """);
            }
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Не вдалося ініціалізувати SQLite базу zomboid.db", e);
        }
    }

    public synchronized void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Помилка закриття SQLite", e);
            }
        }
    }

    public synchronized PlayerSurvivalState loadPlayerState(UUID uuid) {
        PlayerSurvivalState state = new PlayerSurvivalState(uuid);
        if (connection == null) return state;

        String sql = "SELECT * FROM player_states WHERE uuid = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    state.thirst = rs.getDouble("thirst");
                    state.temperature = rs.getDouble("temperature");
                    state.bleeding = rs.getInt("bleeding") == 1;
                    state.bleedingSeverity = rs.getInt("bleeding_severity");
                    state.bleedingTimer = rs.getInt("bleeding_timer");
                    state.dirtyBandageTimer = rs.getInt("dirty_bandage_timer");
                    state.fracture = rs.getInt("fracture") == 1;
                    state.splintRecoverySeconds = rs.getInt("splint_recovery");
                    state.plagueStage = rs.getInt("plague_stage");
                    state.plagueTimer = rs.getInt("plague_timer");
                    state.pendingInfectionRisk = rs.getInt("pending_infection_risk");
                    state.woundInfectionDelay = rs.getInt("wound_infection_delay");
                    state.panicLevel = rs.getInt("panic_level");
                    state.daysSurvived = rs.getInt("days_survived");
                    state.lastWorldDay = rs.getLong("last_world_day");
                    state.zombiesKilled = rs.getInt("zombies_killed");
                    state.starterGiven = rs.getInt("starter_given") == 1;
                    state.hudEnabled = rs.getInt("hud_enabled") == 1;
                }
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка завантаження стану гравця " + uuid, e);
        }
        return state;
    }

    public synchronized void savePlayerState(PlayerSurvivalState s) {
        if (connection == null || s == null) return;
        String sql = """
            INSERT INTO player_states (
                uuid, thirst, temperature, bleeding, bleeding_severity, bleeding_timer, dirty_bandage_timer,
                fracture, splint_recovery, plague_stage, plague_timer, pending_infection_risk,
                wound_infection_delay, panic_level, days_survived, last_world_day, zombies_killed,
                starter_given, hud_enabled
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(uuid) DO UPDATE SET
                thirst=excluded.thirst, temperature=excluded.temperature, bleeding=excluded.bleeding,
                bleeding_severity=excluded.bleeding_severity, bleeding_timer=excluded.bleeding_timer,
                dirty_bandage_timer=excluded.dirty_bandage_timer, fracture=excluded.fracture,
                splint_recovery=excluded.splint_recovery, plague_stage=excluded.plague_stage,
                plague_timer=excluded.plague_timer, pending_infection_risk=excluded.pending_infection_risk,
                wound_infection_delay=excluded.wound_infection_delay, panic_level=excluded.panic_level,
                days_survived=excluded.days_survived, last_world_day=excluded.last_world_day,
                zombies_killed=excluded.zombies_killed, starter_given=excluded.starter_given,
                hud_enabled=excluded.hud_enabled;
        """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, s.uuid.toString());
            ps.setDouble(2, s.thirst);
            ps.setDouble(3, s.temperature);
            ps.setInt(4, s.bleeding ? 1 : 0);
            ps.setInt(5, s.bleedingSeverity);
            ps.setInt(6, s.bleedingTimer);
            ps.setInt(7, s.dirtyBandageTimer);
            ps.setInt(8, s.fracture ? 1 : 0);
            ps.setInt(9, s.splintRecoverySeconds);
            ps.setInt(10, s.plagueStage);
            ps.setInt(11, s.plagueTimer);
            ps.setInt(12, s.pendingInfectionRisk);
            ps.setInt(13, s.woundInfectionDelay);
            ps.setInt(14, s.panicLevel);
            ps.setInt(15, s.daysSurvived);
            ps.setLong(16, s.lastWorldDay);
            ps.setInt(17, s.zombiesKilled);
            ps.setInt(18, s.starterGiven ? 1 : 0);
            ps.setInt(19, s.hudEnabled ? 1 : 0);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка збереження стану гравця " + s.uuid, e);
        }
    }

    public record CorpseRecord(UUID mobUuid, UUID ownerUuid, String ownerName, String world, double x, double y, double z, List<ItemStack> items) {}

    public synchronized void saveCorpse(UUID mobUuid, UUID ownerUuid, String ownerName, String world, double x, double y, double z, List<ItemStack> items) {
        if (connection == null) return;
        byte[] serialized = ItemStack.serializeItemsAsBytes(items.toArray(new ItemStack[0]));
        String b64 = Base64.getEncoder().encodeToString(serialized);
        String sql = """
            INSERT OR REPLACE INTO corpse_zombies (mob_uuid, owner_uuid, owner_name, world, x, y, z, inventory_b64, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?);
        """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, mobUuid.toString());
            ps.setString(2, ownerUuid.toString());
            ps.setString(3, ownerName);
            ps.setString(4, world);
            ps.setDouble(5, x);
            ps.setDouble(6, y);
            ps.setDouble(7, z);
            ps.setString(8, b64);
            ps.setLong(9, System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка збереження трупа " + mobUuid, e);
        }
    }

    public synchronized void deleteCorpse(UUID mobUuid) {
        if (connection == null) return;
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM corpse_zombies WHERE mob_uuid = ?")) {
            ps.setString(1, mobUuid.toString());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка видалення трупа " + mobUuid, e);
        }
    }

    public synchronized List<CorpseRecord> loadAllCorpses() {
        List<CorpseRecord> out = new ArrayList<>();
        if (connection == null) return out;
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT * FROM corpse_zombies")) {
            while (rs.next()) {
                byte[] bytes = Base64.getDecoder().decode(rs.getString("inventory_b64"));
                ItemStack[] arr = ItemStack.deserializeItemsFromBytes(bytes);
                List<ItemStack> items = new ArrayList<>();
                for (ItemStack item : arr) {
                    if (item != null && !item.getType().isAir()) {
                        items.add(item);
                    }
                }
                out.add(new CorpseRecord(
                        UUID.fromString(rs.getString("mob_uuid")),
                        UUID.fromString(rs.getString("owner_uuid")),
                        rs.getString("owner_name"),
                        rs.getString("world"),
                        rs.getDouble("x"),
                        rs.getDouble("y"),
                        rs.getDouble("z"),
                        items
                ));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка читання трупів", e);
        }
        return out;
    }

    public record BarricadeRecord(String blockKey, String world, int x, int y, int z, int planks, int hp, UUID ownerUuid) {}

    public synchronized void upsertBarricade(BarricadeRecord b) {
        if (connection == null) return;
        String sql = """
            INSERT OR REPLACE INTO barricades (block_key, world, x, y, z, planks, hp, owner_uuid)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?);
        """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, b.blockKey());
            ps.setString(2, b.world());
            ps.setInt(3, b.x());
            ps.setInt(4, b.y());
            ps.setInt(5, b.z());
            ps.setInt(6, b.planks());
            ps.setInt(7, b.hp());
            ps.setString(8, b.ownerUuid() != null ? b.ownerUuid().toString() : null);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка збереження барикади " + b.blockKey(), e);
        }
    }

    public synchronized void deleteBarricade(String blockKey) {
        if (connection == null) return;
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM barricades WHERE block_key = ?")) {
            ps.setString(1, blockKey);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка видалення барикади " + blockKey, e);
        }
    }

    public synchronized List<BarricadeRecord> loadAllBarricades() {
        List<BarricadeRecord> out = new ArrayList<>();
        if (connection == null) return out;
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT * FROM barricades")) {
            while (rs.next()) {
                String ownerStr = rs.getString("owner_uuid");
                out.add(new BarricadeRecord(
                        rs.getString("block_key"),
                        rs.getString("world"),
                        rs.getInt("x"),
                        rs.getInt("y"),
                        rs.getInt("z"),
                        rs.getInt("planks"),
                        rs.getInt("hp"),
                        ownerStr != null ? UUID.fromString(ownerStr) : null
                ));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка читання барикад", e);
        }
        return out;
    }

    public record LootContainerRecord(String blockKey, String world, int x, int y, int z, String profile, long lastLootedAt) {}

    public synchronized void upsertLootContainer(LootContainerRecord r) {
        if (connection == null) return;
        String sql = """
            INSERT OR REPLACE INTO loot_containers (block_key, world, x, y, z, profile, last_looted_at)
            VALUES (?, ?, ?, ?, ?, ?, ?);
        """;
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, r.blockKey());
            ps.setString(2, r.world());
            ps.setInt(3, r.x());
            ps.setInt(4, r.y());
            ps.setInt(5, r.z());
            ps.setString(6, r.profile());
            ps.setLong(7, r.lastLootedAt());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка збереження контейнера луту " + r.blockKey(), e);
        }
    }

    public synchronized List<LootContainerRecord> loadAllLootContainers() {
        List<LootContainerRecord> out = new ArrayList<>();
        if (connection == null) return out;
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT * FROM loot_containers")) {
            while (rs.next()) {
                out.add(new LootContainerRecord(
                        rs.getString("block_key"),
                        rs.getString("world"),
                        rs.getInt("x"),
                        rs.getInt("y"),
                        rs.getInt("z"),
                        rs.getString("profile"),
                        rs.getLong("last_looted_at")
                ));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка читання контейнерів луту", e);
        }
        return out;
    }

    public record PoiRecord(String poiKey, String poiType, String world, int x, int y, int z, int radius) {}

    public synchronized void insertPoi(PoiRecord p) {
        if (connection == null) return;
        String sql = "INSERT OR IGNORE INTO generated_pois (poi_key, poi_type, world, x, y, z, radius) VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, p.poiKey());
            ps.setString(2, p.poiType());
            ps.setString(3, p.world());
            ps.setInt(4, p.x());
            ps.setInt(5, p.y());
            ps.setInt(6, p.z());
            ps.setInt(7, p.radius());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка збереження POI " + p.poiKey(), e);
        }
    }

    public synchronized List<PoiRecord> loadAllPois() {
        List<PoiRecord> out = new ArrayList<>();
        if (connection == null) return out;
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT * FROM generated_pois")) {
            while (rs.next()) {
                out.add(new PoiRecord(
                        rs.getString("poi_key"),
                        rs.getString("poi_type"),
                        rs.getString("world"),
                        rs.getInt("x"),
                        rs.getInt("y"),
                        rs.getInt("z"),
                        rs.getInt("radius")
                ));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "Помилка читання POI", e);
        }
        return out;
    }
}
