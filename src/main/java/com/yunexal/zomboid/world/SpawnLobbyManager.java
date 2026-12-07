package com.yunexal.zomboid.world;

import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.squad.SquadManager;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import com.yunexal.zomboid.storage.DatabaseManager;
import com.yunexal.zomboid.ui.CraftGuideGUI;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Levelled;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public class SpawnLobbyManager implements Listener, TabExecutor {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    public static final int BASE_Y = 64;
    private static final int WILD_PIT_X = 0;
    private static final int WILD_PIT_Z = 2;
    private static final int KINGDOM_PIT_X = 14;
    private static final int KINGDOM_PIT_Z = 2;

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final SquadManager squadManager;
    private final CraftGuideGUI craftGuideGUI;
    private final DatabaseManager db;
    private final NamespacedKey standKey;

    private final Map<UUID, Long> pitCooldown = new ConcurrentHashMap<>();
    private final Map<UUID, Long> rtpCommandCooldown = new ConcurrentHashMap<>();
    private final Map<UUID, Long> fallImmunityUntil = new ConcurrentHashMap<>();
    private final Map<UUID, WarmupTask> activeWarmups = new ConcurrentHashMap<>();

    private World spawnWorld;
    private BukkitTask tickTask;
    private double vortexAngle = 0.0;

    private record WarmupTask(Location startLoc, BukkitTask task) {}

    public SpawnLobbyManager(Plugin plugin, ZomboidConfig cfg, StateManager stateManager,
                             SquadManager squadManager, CraftGuideGUI craftGuideGUI, DatabaseManager db) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.squadManager = squadManager;
        this.craftGuideGUI = craftGuideGUI;
        this.db = db;
        this.standKey = new NamespacedKey(plugin, "zomboid_spawn_npc");
    }

    public void init() {
        World existing = Bukkit.getWorld(cfg.spawnWorldName);
        if (existing == null) {
            WorldCreator wc = new WorldCreator(cfg.spawnWorldName);
            wc.generator(new VoidChunkGenerator());
            wc.generateStructures(false);
            wc.type(WorldType.FLAT);
            existing = wc.createWorld();
        }
        this.spawnWorld = existing;
        if (spawnWorld != null) {
            configureSpawnWorldRules(spawnWorld);
            spawnWorld.setSpawnLocation(0, BASE_Y + 2, -18);
            buildSanctuaryIfNeeded(false);
        }
        startTickTask();
    }

    public void shutdown() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
    }

    public boolean isSpawnWorld(World world) {
        return world != null && spawnWorld != null && world.getName().equals(spawnWorld.getName());
    }

    public Location getSpawnLocation() {
        if (spawnWorld == null) {
            World main = Bukkit.getWorld(cfg.worldName);
            return main != null ? main.getSpawnLocation() : Bukkit.getWorlds().getFirst().getSpawnLocation();
        }
        return new Location(spawnWorld, 0.5, BASE_Y + 2.1, -18.5, 0.0f, 4.0f);
    }

    private void configureSpawnWorldRules(World w) {
        w.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        w.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        w.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        w.setGameRule(GameRule.DO_FIRE_TICK, false);
        w.setGameRule(GameRule.MOB_GRIEFING, false);
        w.setGameRule(GameRule.FALL_DAMAGE, false);
        w.setGameRule(GameRule.ANNOUNCE_ADVANCEMENTS, false);
        w.setGameRule(GameRule.KEEP_INVENTORY, true);
        w.setTime(13400L);
        w.setStorm(false);
        w.setThundering(false);
        w.setDifficulty(Difficulty.PEACEFUL);
    }

    public void buildSanctuaryIfNeeded(boolean force) {
        if (spawnWorld == null) return;
        Block marker = spawnWorld.getBlockAt(0, 44, WILD_PIT_Z);
        if (!force && marker.getType() == Material.BEACON) {
            return;
        }
        buildMedievalSanctuary(spawnWorld);
    }

    private void buildMedievalSanctuary(World w) {
        // Clear volume & old holograms/stands
        for (int x = -28; x <= 28; x++) {
            for (int z = -28; z <= 28; z++) {
                for (int y = 36; y <= 88; y++) {
                    Block b = w.getBlockAt(x, y, z);
                    if (!b.getType().isAir()) b.setType(Material.AIR, false);
                }
            }
        }
        for (Entity e : w.getEntities()) {
            if (e instanceof TextDisplay || e instanceof ArmorStand) e.remove();
        }

        // 1. Floating Medieval Bastion Rock Island & Stone-Brick Courtyard (radius 24)
        for (int x = -24; x <= 24; x++) {
            for (int z = -24; z <= 24; z++) {
                double r = Math.hypot(x, z);
                if (r > 23.8) continue;

                double crag = 3.5 * Math.sin(x * 0.35) * Math.cos(z * 0.35) + 1.8 * Math.cos((x + z) * 0.5);
                int depth = Math.max(2, (int) Math.round(17.0 * Math.pow(1.0 - r / 24.5, 1.25) + crag));
                int bottomY = Math.max(39, BASE_Y - depth);

                for (int y = BASE_Y - 1; y >= bottomY; y--) {
                    Material m = (y >= BASE_Y - 2) ? Material.STONE_BRICKS
                            : ((x * 5 + y * 3 + z * 7) % 4 == 0 ? Material.MOSSY_COBBLESTONE : Material.COBBLESTONE);
                    if (y <= bottomY + 2) m = Material.DEEPSLATE;
                    w.getBlockAt(x, y, z).setType(m, false);
                }

                // Courtyard floor at BASE_Y
                Material top = (r > 21.5) ? Material.STONE_BRICKS
                        : (((x * 3 + z * 5) & 3) == 0 ? Material.MOSSY_STONE_BRICKS
                        : (((x + z) & 3) == 0 ? Material.GRAVEL : Material.COBBLESTONE));
                w.getBlockAt(x, BASE_Y, z).setType(top, false);

                // Perimeter medieval crenellated battlements
                if (r >= 22.3 && r <= 23.8) {
                    for (int h = 1; h <= 3; h++) {
                        w.getBlockAt(x, BASE_Y + h, z).setType(h == 3 ? Material.SPRUCE_FENCE : Material.STONE_BRICKS, false);
                    }
                    if (((x + z) & 1) == 0) {
                        w.getBlockAt(x, BASE_Y + 4, z).setType(Material.STONE_BRICK_SLAB, false);
                    }
                }
            }
        }

        // 2. North Arrival Platform & Timber Archway at (0, BASE_Y + 1, -18)
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -21; dz <= -15; dz++) {
                w.getBlockAt(dx, BASE_Y + 1, dz).setType(Material.SPRUCE_PLANKS, false);
            }
        }
        for (int dx = -3; dx <= 3; dx++) {
            w.getBlockAt(dx, BASE_Y + 1, -14).setType(Material.STONE_BRICK_SLAB, false);
        }
        for (int h = 2; h <= 6; h++) {
            w.getBlockAt(-4, BASE_Y + h, -18).setType(Material.DARK_OAK_LOG, false);
            w.getBlockAt(4, BASE_Y + h, -18).setType(Material.DARK_OAK_LOG, false);
        }
        for (int dx = -4; dx <= 4; dx++) {
            w.getBlockAt(dx, BASE_Y + 6, -18).setType(Material.DARK_OAK_LOG, false);
            w.getBlockAt(dx, BASE_Y + 7, -18).setType(Material.STONE_BRICK_SLAB, false);
        }
        w.getBlockAt(-3, BASE_Y + 5, -18).setType(Material.LANTERN, false);
        w.getBlockAt(3, BASE_Y + 5, -18).setType(Material.LANTERN, false);

        // 3. Central Wild RTP Pit at (0, BASE_Y, 2)
        carveRtpPit(w, WILD_PIT_X, WILD_PIT_Z, 4, Material.DARK_OAK_LOG, Material.DEEPSLATE_BRICKS);
        w.getBlockAt(WILD_PIT_X, 44, WILD_PIT_Z).setType(Material.BEACON, false);

        // 4. East Kingdom Drop Pit at (14, BASE_Y, 2)
        carveRtpPit(w, KINGDOM_PIT_X, KINGDOM_PIT_Z, 3, Material.SPRUCE_LOG, Material.MOSSY_STONE_BRICKS);

        // 5. West Infirmary & Squad Pavilion at (-14, BASE_Y, 2) with proper 2-block beds!
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                w.getBlockAt(-14 + dx, BASE_Y, 2 + dz).setType(Material.SPRUCE_PLANKS, false);
                w.getBlockAt(-14 + dx, BASE_Y + 4, 2 + dz).setType(
                        (Math.abs(dx) + Math.abs(dz)) % 2 == 0 ? Material.WHITE_WOOL : Material.RED_WOOL, false);
            }
        }
        for (int[] p : new int[][]{{-4, -4}, {4, -4}, {-4, 4}, {4, 4}}) {
            for (int h = 1; h <= 3; h++) {
                w.getBlockAt(-14 + p[0], BASE_Y + h, 2 + p[1]).setType(Material.DARK_OAK_LOG, false);
            }
        }
        // Two proper full 2-block hospital beds!
        MedievalWorldGenerator.placeBed(w, -17, BASE_Y + 1, 4, Material.RED_BED, BlockFace.NORTH);
        MedievalWorldGenerator.placeBed(w, -15, BASE_Y + 1, 4, Material.WHITE_BED, BlockFace.NORTH);

        // Campfire + Boiling Water Cauldron + Crafting Table + Smoker
        w.getBlockAt(-11, BASE_Y + 1, 4).setType(Material.CAMPFIRE, false);
        Block caul = w.getBlockAt(-11, BASE_Y + 2, 4);
        caul.setType(Material.WATER_CAULDRON, false);
        if (caul.getBlockData() instanceof Levelled lvl) {
            lvl.setLevel(lvl.getMaximumLevel());
            caul.setBlockData(lvl, false);
        }
        w.getBlockAt(-17, BASE_Y + 1, -1).setType(Material.CRAFTING_TABLE, false);
        w.getBlockAt(-16, BASE_Y + 1, -1).setType(Material.SMOKER, false);

        // Corner courtyard lantern posts
        for (int[] lp : new int[][]{{-8, -8}, {8, -8}, {-8, 10}, {8, 10}}) {
            w.getBlockAt(lp[0], BASE_Y + 1, lp[1]).setType(Material.SPRUCE_FENCE, false);
            w.getBlockAt(lp[0], BASE_Y + 2, lp[1]).setType(Material.SPRUCE_FENCE, false);
            w.getBlockAt(lp[0], BASE_Y + 3, lp[1]).setType(Material.LANTERN, false);
        }

        // Interactive NPCs & Holograms
        spawnSanctuaryNpcsAndHolograms(w);
        plugin.getLogger().info("[SpawnLobby] Карантинну Цитадель у світі '" + w.getName() + "' збудовано.");
    }

    private void carveRtpPit(World w, int cx, int cz, int radius, Material rimLog, Material wallBlock) {
        for (int dx = -radius - 1; dx <= radius + 1; dx++) {
            for (int dz = -radius - 1; dz <= radius + 1; dz++) {
                double r = Math.hypot(dx, dz);
                int x = cx + dx;
                int z = cz + dz;
                if (r <= radius - 0.3) {
                    for (int y = BASE_Y; y >= BASE_Y - 8; y--) {
                        w.getBlockAt(x, y, z).setType(Material.AIR, false);
                    }
                    w.getBlockAt(x, BASE_Y - 9, z).setType(Material.BLACK_CONCRETE, false);
                } else if (r <= radius + 0.8) {
                    w.getBlockAt(x, BASE_Y, z).setType(rimLog, false);
                    for (int y = BASE_Y - 1; y >= BASE_Y - 8; y--) {
                        w.getBlockAt(x, y, z).setType(wallBlock, false);
                    }
                }
            }
        }
    }

    private void spawnSanctuaryNpcsAndHolograms(World w) {
        spawnHologram(w, 0.5, BASE_Y + 5.2, -12.5,
                "<#2ECC71><bold>КАРАНТИННА ЦИТАДЕЛЬ ZOMBOID</bold>\n"
                        + "<gray>Безпечний бастіон вцілілих перед вилазкою\n"
                        + "<#F0B90B>Стрибніть у браму-яму <gray>або введіть <#00F0FF>/rtp <gray>чи <#2ECC71>/squad");

        spawnHologram(w, WILD_PIT_X + 0.5, BASE_Y + 3.2, WILD_PIT_Z + 0.5,
                "<#2ECC71><bold>ВИЛАЗКА У ДИКІ ЗЕМЛІ (/rtp)</bold>\n"
                        + "<gray>Радіус: <white>" + cfg.rtpMinRadius + " – " + cfg.rtpMaxRadius + " бл.\n"
                        + "<#3FB950>Якщо ви у Загоні (/squad) — висаджує всю групу разом!");

        spawnHologram(w, KINGDOM_PIT_X + 0.5, BASE_Y + 3.0, KINGDOM_PIT_Z + 0.5,
                "<#F0B90B><bold>ВИСАДКА БІЛЯ КОРОЛІВСТВА</bold>\n"
                        + "<gray>Команда: <white>/rtp kingdom\n"
                        + "<yellow>Десантує загін неподалік мурів випадкового королівства");

        spawnNpcStand(w, -12.5, BASE_Y + 1.0, 0.5, -45f, Material.KNOWLEDGE_BOOK, Material.LEATHER_CHESTPLATE,
                "craftguide", "<#F0B90B><bold>МАЙСТЕР РЕЦЕПТІВ</bold>\n<gray>[ПКМ] Відкрити /craftguide");

        spawnNpcStand(w, -12.5, BASE_Y + 1.0, 3.5, -135f, Material.GOAT_HORN, Material.CHAINMAIL_CHESTPLATE,
                "squad", "<#2ECC71><bold>КОМАНДИР ЗАГОНІВ</bold>\n<gray>[ПКМ] Кооператив та /squad");

        spawnNpcStand(w, -15.5, BASE_Y + 1.0, 1.5, -90f, Material.POTION, Material.IRON_CHESTPLATE,
                "heal_spawn", "<#00F0FF><bold>ПОЛЬОВИЙ ЛІКАР</bold>\n<gray>[ПКМ] Відновити воду й тепло");
    }

    private void spawnHologram(World w, double x, double y, double z, String miniText) {
        TextDisplay td = (TextDisplay) w.spawnEntity(new Location(w, x, y, z), EntityType.TEXT_DISPLAY);
        td.text(MM.deserialize(miniText));
        td.setBillboard(Display.Billboard.CENTER);
        td.setSeeThrough(false);
        td.setShadowed(true);
        td.setBackgroundColor(Color.fromARGB(140, 12, 16, 20));
    }

    private void spawnNpcStand(World w, double x, double y, double z, float yaw,
                               Material handMat, Material chestMat, String action, String holoText) {
        Location loc = new Location(w, x, y, z, yaw, 0f);
        ArmorStand stand = (ArmorStand) w.spawnEntity(loc, EntityType.ARMOR_STAND);
        stand.setInvisible(false);
        stand.setInvulnerable(true);
        stand.setGravity(false);
        stand.setBasePlate(false);
        stand.setArms(true);
        stand.setPersistent(true);
        stand.getEquipment().setItemInMainHand(new ItemStack(handMat));
        stand.getEquipment().setChestplate(new ItemStack(chestMat));
        stand.getPersistentDataContainer().set(standKey, PersistentDataType.STRING, action);

        spawnHologram(w, x, y + 2.55, z, holoText);
    }

    // ==================== TICK TASK (PORTAL VORTEX & PIT DETECTION) ====================

    private void startTickTask() {
        this.tickTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (spawnWorld == null || spawnWorld.getPlayers().isEmpty()) return;
            vortexAngle += 0.30;

            spawnVortex(spawnWorld, WILD_PIT_X + 0.5, BASE_Y + 0.4, WILD_PIT_Z + 0.5, 3.6, Particle.HAPPY_VILLAGER, Particle.PORTAL);
            spawnVortex(spawnWorld, KINGDOM_PIT_X + 0.5, BASE_Y + 0.4, KINGDOM_PIT_Z + 0.5, 2.5, Particle.FLAME, Particle.SOUL_FIRE_FLAME);

            for (Player p : spawnWorld.getPlayers()) {
                Location loc = p.getLocation();
                double dWild = Math.hypot(loc.getX() - (WILD_PIT_X + 0.5), loc.getZ() - (WILD_PIT_Z + 0.5));
                if (dWild <= 4.1 && loc.getY() <= BASE_Y - 2.0) {
                    triggerGroupOrSoloRtp(p, false);
                    continue;
                }
                double dKingdom = Math.hypot(loc.getX() - (KINGDOM_PIT_X + 0.5), loc.getZ() - (KINGDOM_PIT_Z + 0.5));
                if (dKingdom <= 3.1 && loc.getY() <= BASE_Y - 2.0) {
                    triggerGroupOrSoloRtp(p, true);
                    continue;
                }
                if (loc.getY() < 38.0) {
                    p.teleport(getSpawnLocation());
                }
            }
        }, 4L, 4L);
    }

    private void spawnVortex(World w, double cx, double y, double cz, double r, Particle p1, Particle p2) {
        for (int i = 0; i < 4; i++) {
            double a = vortexAngle + (Math.PI * 0.5 * i);
            w.spawnParticle(p1, cx + Math.cos(a) * r, y, cz + Math.sin(a) * r, 1, 0.08, 0.2, 0.08, 0.01);
            w.spawnParticle(p2, cx + Math.cos(-a) * (r * 0.6), y - 2.0, cz + Math.sin(-a) * (r * 0.6), 2, 0.1, 0.2, 0.1, 0.01);
        }
    }

    // ==================== GROUP / SOLO RTP DEPLOYMENT ====================

    public void triggerGroupOrSoloRtp(Player initiator, boolean nearKingdom) {
        long now = System.currentTimeMillis();
        Long cd = pitCooldown.get(initiator.getUniqueId());
        if (cd != null && now < cd) return;
        pitCooldown.put(initiator.getUniqueId(), now + 4000L);

        World targetWorld = Bukkit.getWorld(cfg.worldName);
        if (targetWorld == null) {
            initiator.teleport(getSpawnLocation());
            initiator.sendMessage(Component.text("Основний світ виживання ще завантажується.", NamedTextColor.RED));
            return;
        }

        // Collect Squadmates standing in the Spawn Sanctuary (within 20 blocks) to deploy together!
        List<Player> deployGroup = new ArrayList<>();
        deployGroup.add(initiator);
        if (isSpawnWorld(initiator.getWorld())) {
            for (Player mate : squadManager.getOnlineSquadmates(initiator)) {
                if (!mate.equals(initiator) && isSpawnWorld(mate.getWorld())
                        && mate.getLocation().distanceSquared(initiator.getLocation()) <= 22.0 * 22.0) {
                    deployGroup.add(mate);
                    pitCooldown.put(mate.getUniqueId(), now + 4000L);
                }
            }
        }

        findSafeDeploymentAsync(targetWorld, nearKingdom, 0, safeLoc -> {
            if (safeLoc == null) {
                if (isSpawnWorld(initiator.getWorld())) initiator.teleport(getSpawnLocation());
                initiator.sendMessage(Component.text("Не вдалося підібрати безпечну суху точку, спробуйте ще раз!", NamedTextColor.RED));
                return;
            }

            boolean isGroup = deployGroup.size() > 1;
            for (int i = 0; i < deployGroup.size(); i++) {
                Player member = deployGroup.get(i);
                if (!member.isOnline()) continue;

                double offsetAngle = (2.0 * Math.PI * i) / Math.max(1, deployGroup.size());
                double offsetR = (i == 0) ? 0.0 : 1.8;
                int mx = safeLoc.getBlockX() + (int) Math.round(Math.cos(offsetAngle) * offsetR);
                int mz = safeLoc.getBlockZ() + (int) Math.round(Math.sin(offsetAngle) * offsetR);
                int my = targetWorld.getHighestBlockYAt(mx, mz) + 1;
                Location memberDest = new Location(targetWorld, mx + 0.5, my, mz + 0.5, safeLoc.getYaw(), 0f);

                fallImmunityUntil.put(member.getUniqueId(), System.currentTimeMillis() + 5000L);
                member.teleportAsync(memberDest).thenAccept(ok -> {
                    if (ok) {
                        member.playSound(memberDest, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 0.95f);
                        String titleStr = nearKingdom ? "<#F0B90B><bold>ОКОЛИЦІ КОРОЛІВСТВА</bold>"
                                : (isGroup ? "<#2ECC71><bold>ВИСАДКА ЗАГОНУ</bold>" : "<#2ECC71><bold>ДИКІ ЗЕМЛІ</bold>");
                        String subStr = "<gray>Координати: <white>" + memberDest.getBlockX() + ", " + memberDest.getBlockY() + ", " + memberDest.getBlockZ();
                        member.showTitle(Title.title(MM.deserialize(titleStr), MM.deserialize(subStr),
                                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2200), Duration.ofMillis(400))));
                        member.sendMessage(MM.deserialize("<#2ECC71>[Zomboid] <gray>Ви десантувались на <white>("
                                + memberDest.getBlockX() + ", " + memberDest.getBlockY() + ", " + memberDest.getBlockZ() + ")<gray>"
                                + (isGroup ? " разом із загоном (" + deployGroup.size() + " гравц.)!" : "!")));
                    }
                });
            }
        });
    }

    private void findSafeDeploymentAsync(World world, boolean nearKingdom, int attempt, java.util.function.Consumer<Location> callback) {
        if (attempt >= 24) {
            Location ws = world.getSpawnLocation();
            int sy = world.getHighestBlockYAt(ws.getBlockX(), ws.getBlockZ());
            callback.accept(new Location(world, ws.getBlockX() + 0.5, sy + 1.0, ws.getBlockZ() + 0.5));
            return;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int targetX;
        int targetZ;

        List<DatabaseManager.PoiRecord> kingdoms = new ArrayList<>();
        if (nearKingdom) {
            for (DatabaseManager.PoiRecord p : db.loadAllPois()) {
                if ("KINGDOM".equalsIgnoreCase(p.poiType()) || "TOWN".equalsIgnoreCase(p.poiType())) {
                    kingdoms.add(p);
                }
            }
        }

        if (nearKingdom && !kingdoms.isEmpty()) {
            DatabaseManager.PoiRecord k = kingdoms.get(rng.nextInt(kingdoms.size()));
            double ang = rng.nextDouble(Math.PI * 2.0);
            double wallR = Math.max(44, k.radius());
            double dist = wallR + 12.0 + rng.nextDouble(24.0); // Safely right outside the Kingdom walls!
            targetX = k.x() + (int) Math.round(Math.cos(ang) * dist);
            targetZ = k.z() + (int) Math.round(Math.sin(ang) * dist);
        } else {
            double ang = rng.nextDouble(Math.PI * 2.0);
            double dist = cfg.rtpMinRadius + rng.nextDouble(Math.max(100, cfg.rtpMaxRadius - cfg.rtpMinRadius));
            targetX = (int) Math.round(cfg.borderCenterX + Math.cos(ang) * dist);
            targetZ = (int) Math.round(cfg.borderCenterZ + Math.sin(ang) * dist);
        }

        int half = (int) (cfg.borderDiameter / 2.0) - 80;
        final int cx = Math.max(-half, Math.min(half, targetX));
        final int cz = Math.max(-half, Math.min(half, targetZ));

        world.getChunkAtAsync(cx >> 4, cz >> 4, true).whenComplete((chunk, ex) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    int y = world.getHighestBlockYAt(cx, cz);
                    Block ground = world.getBlockAt(cx, y, cz);
                    Material mat = ground.getType();
                    if (ground.isLiquid() || !mat.isSolid() || y <= world.getSeaLevel() || y > 125
                            || mat == Material.LAVA || mat == Material.MAGMA_BLOCK || mat == Material.CACTUS
                            || mat == Material.CAMPFIRE || mat == Material.FIRE) {
                        findSafeDeploymentAsync(world, nearKingdom, attempt + 1, callback);
                        return;
                    }
                    callback.accept(new Location(world, cx + 0.5, y + 1.0, cz + 0.5));
                })
        );
    }

    // ==================== /spawn AND /rtp COMMANDS ====================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Команда доступна лише для гравців.");
            return true;
        }

        String cmd = command.getName().toLowerCase();
        PlayerSurvivalState st = stateManager.get(player);

        if (cmd.equals("spawn")) {
            if (isSpawnWorld(player.getWorld())) {
                player.teleport(getSpawnLocation());
                player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.1f);
                return true;
            }
            if (st.combatTagUntil > System.currentTimeMillis()) {
                player.sendMessage(Component.text("Ви не можете евакуюватись на спавн під час бою!", NamedTextColor.RED));
                return true;
            }
            startWarmup(player, cfg.spawnWarmupSeconds, "Евакуація до Карантинної Цитаделі", () -> {
                player.teleportAsync(getSpawnLocation()).thenAccept(ok -> {
                    if (ok) {
                        player.playSound(getSpawnLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.1f);
                        player.sendMessage(Component.text("[Zomboid] Ви повернулись до Карантинної Цитаделі.", NamedTextColor.GREEN));
                    }
                });
            });
            return true;
        }

        if (cmd.equals("rtp")) {
            boolean nearKingdom = args.length > 0 && (args[0].equalsIgnoreCase("kingdom") || args[0].equalsIgnoreCase("k"));
            if (isSpawnWorld(player.getWorld())) {
                triggerGroupOrSoloRtp(player, nearKingdom);
                return true;
            }
            if (st.combatTagUntil > System.currentTimeMillis()) {
                player.sendMessage(Component.text("РТП недоступне під час бою!", NamedTextColor.RED));
                return true;
            }
            long now = System.currentTimeMillis();
            Long cd = rtpCommandCooldown.get(player.getUniqueId());
            if (cd != null && now < cd) {
                long rem = (cd - now) / 1000L + 1;
                player.sendMessage(Component.text("Зачекайте ще " + rem + " сек. перед наступним /rtp.", NamedTextColor.RED));
                return true;
            }
            startWarmup(player, 5, "Підготовка до висадки (/rtp)", () -> {
                rtpCommandCooldown.put(player.getUniqueId(), System.currentTimeMillis() + cfg.rtpCooldownSeconds * 1000L);
                triggerGroupOrSoloRtp(player, nearKingdom);
            });
            return true;
        }

        return true;
    }

    private void startWarmup(Player player, int seconds, String label, Runnable onComplete) {
        cancelWarmup(player.getUniqueId());
        Location start = player.getLocation().clone();
        player.sendMessage(Component.text("[Zomboid] " + label + " через " + seconds + " сек. Не рухайтесь!", NamedTextColor.YELLOW));

        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            activeWarmups.remove(player.getUniqueId());
            if (player.isOnline() && !player.isDead()) {
                onComplete.run();
            }
        }, seconds * 20L);
        activeWarmups.put(player.getUniqueId(), new WarmupTask(start, task));
    }

    private void cancelWarmup(UUID uuid) {
        WarmupTask wt = activeWarmups.remove(uuid);
        if (wt != null) wt.task().cancel();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("rtp") && args.length == 1) {
            return List.of("wild", "kingdom");
        }
        return Collections.emptyList();
    }

    // ==================== SPAWN WORLD PROTECTION & ROUTING EVENTS ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.hasPlayedBefore() || isSpawnWorld(player.getWorld())) {
            player.teleport(getSpawnLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (event.isBedSpawn() || event.isAnchorSpawn()) return;
        event.setRespawnLocation(getSpawnLocation());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWarmupMove(PlayerMoveEvent event) {
        WarmupTask wt = activeWarmups.get(event.getPlayer().getUniqueId());
        if (wt == null) return;
        Location from = wt.startLoc();
        Location to = event.getTo();
        if (from.getWorld() != to.getWorld() || from.distanceSquared(to) > 0.25) {
            cancelWarmup(event.getPlayer().getUniqueId());
            event.getPlayer().sendMessage(Component.text("Телепортацію скасовано через рух!", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageInSpawnOrFall(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        cancelWarmup(player.getUniqueId());

        if (isSpawnWorld(player.getWorld())) {
            event.setCancelled(true);
            return;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL) {
            Long until = fallImmunityUntil.get(player.getUniqueId());
            if (until != null && System.currentTimeMillis() <= until) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHungerInSpawn(FoodLevelChangeEvent event) {
        if (isSpawnWorld(event.getEntity().getWorld())) {
            event.setCancelled(true);
            event.setFoodLevel(20);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreakInSpawn(BlockBreakEvent event) {
        if (isSpawnWorld(event.getBlock().getWorld())
                && !(event.getPlayer().hasPermission("zomboid.admin") && event.getPlayer().getGameMode() == GameMode.CREATIVE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlaceInSpawn(BlockPlaceEvent event) {
        if (isSpawnWorld(event.getBlock().getWorld())
                && !(event.getPlayer().hasPermission("zomboid.admin") && event.getPlayer().getGameMode() == GameMode.CREATIVE)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractNpcStand(PlayerInteractAtEntityEvent event) {
        if (!isSpawnWorld(event.getRightClicked().getWorld())) return;
        if (event.getHand() != EquipmentSlot.HAND) {
            event.setCancelled(true);
            return;
        }
        if (event.getRightClicked() instanceof ArmorStand stand) {
            event.setCancelled(true);
            handleNpcAction(event.getPlayer(), stand);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPunchNpcStand(EntityDamageByEntityEvent event) {
        if (!isSpawnWorld(event.getEntity().getWorld())) return;
        event.setCancelled(true);
        if (event.getDamager() instanceof Player player && event.getEntity() instanceof ArmorStand stand) {
            handleNpcAction(player, stand);
        }
    }

    private void handleNpcAction(Player player, ArmorStand stand) {
        String action = stand.getPersistentDataContainer().get(standKey, PersistentDataType.STRING);
        if (action == null) return;
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
        switch (action) {
            case "craftguide" -> craftGuideGUI.open(player);
            case "squad" -> player.performCommand("squad");
            case "heal_spawn" -> {
                PlayerSurvivalState st = stateManager.get(player);
                st.thirst = 100.0;
                st.temperature = 68.0;
                player.setFoodLevel(20);
                player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 0.9f, 1.1f);
                st.pushToast(Component.text("Польовий лікар напоїв та зігрів вас перед вилазкою!", NamedTextColor.GREEN), 2500L);
            }
        }
    }

    private static final class VoidChunkGenerator extends ChunkGenerator {
        @Override
        public boolean shouldGenerateNoise() { return false; }
        @Override
        public boolean shouldGenerateSurface() { return false; }
        @Override
        public boolean shouldGenerateCaves() { return false; }
        @Override
        public boolean shouldGenerateDecorations() { return false; }
        @Override
        public boolean shouldGenerateMobs() { return false; }
        @Override
        public boolean shouldGenerateStructures() { return false; }
        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, 0.5, BASE_Y + 2.1, -18.5);
        }
    }
}
