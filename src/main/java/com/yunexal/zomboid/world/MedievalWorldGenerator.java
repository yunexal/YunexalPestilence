package com.yunexal.zomboid.world;

import com.yunexal.zomboid.blocks.BarricadeManager;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.storage.DatabaseManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.sign.Side;
import org.bukkit.plugin.Plugin;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

public class MedievalWorldGenerator {

    public enum BuildingRole {
        CITADEL(LootChestManager.LootProfile.ARMORY),
        TAVERN(LootChestManager.LootProfile.TAVERN),
        HOSPITAL(LootChestManager.LootProfile.MEDICAL),
        FORGE(LootChestManager.LootProfile.ARMORY),
        CHAPEL(LootChestManager.LootProfile.CHURCH),
        WATCHTOWER(LootChestManager.LootProfile.ARMORY),
        COTTAGE(LootChestManager.LootProfile.CAMP);

        public final LootChestManager.LootProfile lootProfile;

        BuildingRole(LootChestManager.LootProfile lootProfile) {
            this.lootProfile = lootProfile;
        }
    }

    public enum RoofStyle {
        GABLE_X, GABLE_Z, HIPPED, BATTLEMENT
    }

    private record Palette(
            Material baseStone, Material ruinedStone, Material upperWall,
            Material timberLog, Material planks, Material roofStairs, Material roofSlab,
            Material doorMat, Material bannerWool, Material carpetMat
    ) {}

    private static final Palette[] PALETTES = {
            new Palette(Material.STONE_BRICKS, Material.CRACKED_STONE_BRICKS, Material.OAK_PLANKS,
                    Material.DARK_OAK_LOG, Material.OAK_PLANKS, Material.DARK_OAK_STAIRS, Material.DARK_OAK_SLAB,
                    Material.OAK_DOOR, Material.RED_WOOL, Material.RED_CARPET),
            new Palette(Material.DEEPSLATE_BRICKS, Material.CRACKED_DEEPSLATE_BRICKS, Material.CALCITE,
                    Material.SPRUCE_LOG, Material.SPRUCE_PLANKS, Material.DEEPSLATE_TILE_STAIRS, Material.DEEPSLATE_TILE_SLAB,
                    Material.SPRUCE_DOOR, Material.BLUE_WOOL, Material.BLUE_CARPET),
            new Palette(Material.COBBLESTONE, Material.MOSSY_COBBLESTONE, Material.SPRUCE_PLANKS,
                    Material.OAK_LOG, Material.SPRUCE_PLANKS, Material.SPRUCE_STAIRS, Material.SPRUCE_SLAB,
                    Material.SPRUCE_DOOR, Material.YELLOW_WOOL, Material.YELLOW_CARPET),
            new Palette(Material.STONE_BRICKS, Material.MOSSY_STONE_BRICKS, Material.MUD_BRICKS,
                    Material.STRIPPED_DARK_OAK_LOG, Material.BIRCH_PLANKS, Material.BRICK_STAIRS, Material.BRICK_SLAB,
                    Material.BIRCH_DOOR, Material.PURPLE_WOOL, Material.PURPLE_CARPET)
    };

    private static final Set<Material> NATURAL_ROCKS = Set.of(
            Material.STONE, Material.ANDESITE, Material.GRANITE, Material.DIORITE,
            Material.DEEPSLATE, Material.TUFF, Material.CALCITE, Material.BLACKSTONE,
            Material.BASALT, Material.SANDSTONE, Material.RED_SANDSTONE, Material.TERRACOTTA,
            Material.COAL_ORE, Material.IRON_ORE, Material.COPPER_ORE, Material.GOLD_ORE
    );

    private static final Set<Material> BUILT_STRUCT_MATS = Set.of(
            Material.STONE_BRICKS, Material.CRACKED_STONE_BRICKS, Material.MOSSY_STONE_BRICKS,
            Material.DEEPSLATE_BRICKS, Material.CRACKED_DEEPSLATE_BRICKS, Material.DEEPSLATE_TILE_STAIRS,
            Material.DEEPSLATE_TILE_SLAB, Material.OAK_PLANKS, Material.SPRUCE_PLANKS, Material.BIRCH_PLANKS,
            Material.DARK_OAK_PLANKS, Material.DARK_OAK_STAIRS, Material.SPRUCE_STAIRS, Material.BRICK_STAIRS,
            Material.OAK_DOOR, Material.SPRUCE_DOOR, Material.BIRCH_DOOR, Material.DARK_OAK_DOOR,
            Material.IRON_BARS, Material.LANTERN, Material.CHEST, Material.BARREL, Material.LADDER,
            Material.BELL, Material.CRAFTING_TABLE, Material.FURNACE, Material.ANVIL, Material.MUD_BRICKS,
            Material.OAK_FENCE, Material.SPRUCE_FENCE, Material.CAMPFIRE, Material.WHITE_WOOL,
            Material.BROWN_WOOL, Material.RED_WOOL, Material.BLUE_WOOL, Material.YELLOW_WOOL, Material.PURPLE_WOOL,
            Material.SMOKER, Material.LECTERN, Material.CAULDRON, Material.WATER_CAULDRON,
            Material.RED_BED, Material.WHITE_BED, Material.HAY_BLOCK, Material.FARMLAND, Material.WHEAT,
            Material.RAIL, Material.STONECUTTER, Material.OAK_SIGN, Material.GOLD_BLOCK
    );

    private record PlannedTask(String key, String type, int cx, int cz, int chunkRadius, boolean persistPoi, Runnable action) {}

    private static final class RoadTracerState {
        final String roadKey;
        final int goalX;
        final int goalZ;
        final SplittableRandom rng;
        int curX;
        int curZ;
        int steps = 0;
        int stalledCount = 0;
        double bestDist;

        RoadTracerState(String roadKey, int startX, int startZ, int goalX, int goalZ, SplittableRandom rng) {
            this.roadKey = roadKey;
            this.curX = startX;
            this.curZ = startZ;
            this.goalX = goalX;
            this.goalZ = goalZ;
            this.rng = rng;
            this.bestDist = Math.hypot(goalX - startX, goalZ - startZ);
        }
    }

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final DatabaseManager db;
    private final LootChestManager lootManager;
    private final BarricadeManager barricadeManager;
    private final Logger logger;
    private final Set<String> completedPois = new HashSet<>();
    private final Queue<PlannedTask> queue = new ArrayDeque<>();
    private boolean processing = false;
    private int processedCount = 0;

    public MedievalWorldGenerator(Plugin plugin, ZomboidConfig cfg, DatabaseManager db,
                                  LootChestManager lootManager, BarricadeManager barricadeManager) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.db = db;
        this.lootManager = lootManager;
        this.barricadeManager = barricadeManager;
        this.logger = plugin.getLogger();
    }

    public void initAndScheduleIfFresh() {
        for (DatabaseManager.PoiRecord p : db.loadAllPois()) {
            completedPois.add(p.poiKey());
        }
        if (!cfg.autoGeneratePoisOnBoot) return;

        World world = Bukkit.getWorld(cfg.worldName);
        if (world == null) return;

        if (completedPois.isEmpty()) {
            logger.info("[WorldGen] Порожній світ — запускаємо генерацію Єдиного Королівства Валленгард (Столиця, 4 герцогські твердині, тракти, маєтки)...");
            planEntireWorld(world, false);
        }
    }

    public int regeneratePlan(World world) {
        planEntireWorld(world, true);
        return queue.size();
    }

    private void planEntireWorld(World world, boolean force) {
        long seed = world.getSeed() ^ cfg.poiSeedSalt;
        SplittableRandom rng = new SplittableRandom(seed);
        int half = (int) (cfg.borderDiameter / 2.0) - 220;
        int originX = (int) cfg.borderCenterX;
        int originZ = (int) cfg.borderCenterZ;

        // 1. Probe for a 100% dry continental plateau for the Grand Royal Capital of Vallengard,
        //    then schedule the Capital, 4 Outer Windmills, and 4 Ducal Provincial Fortresses around it!
        scheduleCapitalProbe(world, originX, originZ, 0, half, rng.split(), force);

        // 3. Rich Provincial Estates (Vassal Hamlets, Abbey Chapels, Coaching Inns, Mines, Lumber Mills, Graveyards)
        for (int h = 0; h < cfg.hamletCount; h++) {
            int hx = originX + rng.nextInt(-half, half + 1);
            int hz = originZ + rng.nextInt(-half, half + 1);
            if (Math.hypot(hx - originX, hz - originZ) < 240) continue;

            int hamletIdx = h;
            SplittableRandom hRng = rng.split();
            enqueueTask("hamlet_" + h, "HAMLET", hx, hz, 3, true, force,
                    () -> buildHamletOrTower(world, hx, hz, hamletIdx, hRng));
        }

        // 4. Crossroads Military Checkpoints, Plague Graveyards, Mine Entrances & Quarantine Camps
        for (int c = 0; c < cfg.roadPoisCount; c++) {
            int cx = originX + rng.nextInt(-half, half + 1);
            int cz = originZ + rng.nextInt(-half, half + 1);
            if (Math.hypot(cx - originX, cz - originZ) < 175) continue;

            int campIdx = c;
            SplittableRandom cRng = rng.split();
            enqueueTask("camp_" + c, "CAMP", cx, cz, 2, true, force,
                    () -> buildSmallPlagueCamp(world, cx, cz, campIdx, cRng));
        }

        processedCount = 0;
        logger.info("[WorldGen] Заплановано початкових вузлів Єдиного Королівства Валленгард: " + queue.size());
        startQueueProcessor(world);
    }

    private void scheduleCapitalProbe(World world, int baseOriginX, int baseOriginZ, int attempt,
                                      int half, SplittableRandom rng, boolean force) {
        int probeX = baseOriginX;
        int probeZ = baseOriginZ;
        if (attempt > 0) {
            double angle = attempt * 2.399963229728653; // Golden angle spiral
            int dist = Math.min(half - 200, 140 + attempt * 85);
            probeX = baseOriginX + (int) Math.round(Math.cos(angle) * dist);
            probeZ = baseOriginZ + (int) Math.round(Math.sin(angle) * dist);
        }
        int px = probeX;
        int pz = probeZ;
        // Stage 1: Fast 1-chunk ocean skip check (chunkRadius = 0 -> loads 1 chunk!)
        enqueuePriorityTask("capital_fast_" + attempt, "CAPITAL_FAST", px, pz, 0, false, true, () -> {
            Block center = findGroundBlock(world, px, pz, true);
            if (center.isLiquid() || center.getY() <= world.getSeaLevel() + 1) {
                if (attempt < 45) {
                    scheduleCapitalProbe(world, baseOriginX, baseOriginZ, attempt + 1, half, rng.split(), force);
                }
                return;
            }
            // Stage 2: Center chunk is dry! Load 5x5 chunks (chunkRadius = 2) and verify 48x48 plateau
            enqueuePriorityTask("capital_probe_" + attempt, "CAPITAL_PROBE", px, pz, 2, false, true, () -> {
                int[] bestCap = evaluateDrySite(world, px, pz, 24, 2);
                if (bestCap == null && attempt < 45) {
                    scheduleCapitalProbe(world, baseOriginX, baseOriginZ, attempt + 1, half, rng.split(), force);
                    return;
                }
                int capX = (bestCap != null) ? bestCap[0] : px;
                int capZ = (bestCap != null) ? bestCap[1] : pz;
                scheduleGrandRoyalCapital(world, capX, capZ, rng.split(), force);

                int kingdoms = Math.max(4, cfg.townCount);
                int maxDist = Math.min(1100, Math.max(740, half - 180));
                for (int k = 0; k < kingdoms; k++) {
                    double baseAngle = (2.0 * Math.PI * k / kingdoms) + (rng.nextDouble() * 0.30 - 0.15);
                    int dist = 620 + rng.nextInt(Math.max(50, maxDist - 620));
                    scheduleKingdomProbe(world, k, baseAngle, dist, capX, capZ, 0, rng.split(), force);
                }
            });
        });
    }

    // ==================== GRAND ROYAL CAPITAL OF VALLENGARD (CENTER, wallR = 64) ====================

    private void scheduleGrandRoyalCapital(World world, int originX, int originZ, SplittableRandom rng, boolean force) {
        Palette royalPal = PALETTES[0];
        int wallR = 64;

        // 1. Royal Capital Heart: Central Royal Citadel, Grand Paved Plaza, Great Stone Well, Market Stalls & Quarantine Sanctuary
        enqueuePriorityTask("capital_0", "KINGDOM", originX, originZ, 3, false, force, () -> {
            buildRoyalCapitalHeart(world, originX, originZ, royalPal, rng.split());
            int centerY = findGroundBlock(world, originX, originZ + 2, true).getY();
            db.insertPoi(new DatabaseManager.PoiRecord("capital_0", "KINGDOM", world.getName(), originX, centerY, originZ, wallR));
            completedPois.add("capital_0");
            logger.info("[WorldGen] Велика Королівська Столиця Валленгард закладена в центрі X:" + originX + " Y:" + centerY + " Z:" + originZ);
        });

        // 2. 4 Capital Curtain Walls (wallR = 64) + 4 Grand Gatehouses + Roadside Signposts
        enqueueTask("cap_wall_n", "K_WALL", originX, originZ - wallR, 4, false, force, () -> {
            buildWallStretchAndGate(world, originX - wallR + 3, originZ - wallR, originX + wallR - 3, originZ - wallR,
                    originX, originZ - wallR, true, royalPal, rng.split());
            buildGrandGatehouse(world, originX, originZ - wallR, true, royalPal, rng.split());
            placeRoadsideSignpost(world, originX + 3, originZ - wallR - 4,
                    "Королівський Тракт", "< Столиця Валленгард", "Провінційна Твердиня >", "Північний Шлях");
        });
        enqueueTask("cap_wall_s", "K_WALL", originX, originZ + wallR, 4, false, force, () -> {
            buildWallStretchAndGate(world, originX - wallR + 3, originZ + wallR, originX + wallR - 3, originZ + wallR,
                    originX, originZ + wallR, true, royalPal, rng.split());
            buildGrandGatehouse(world, originX, originZ + wallR, true, royalPal, rng.split());
            placeRoadsideSignpost(world, originX + 3, originZ + wallR + 4,
                    "Королівський Тракт", "< Столиця Валленгард", "Провінційна Твердиня >", "Південний Шлях");
        });
        enqueueTask("cap_wall_w", "K_WALL", originX - wallR, originZ, 4, false, force, () -> {
            buildWallStretchAndGate(world, originX - wallR, originZ - wallR + 3, originX - wallR, originZ + wallR - 3,
                    originX - wallR, originZ + 2, false, royalPal, rng.split());
            buildGrandGatehouse(world, originX - wallR, originZ + 2, false, royalPal, rng.split());
            placeRoadsideSignpost(world, originX - wallR - 4, originZ + 5,
                    "Королівський Тракт", "< Столиця Валленгард", "Провінційна Твердиня >", "Західний Шлях");
        });
        enqueueTask("cap_wall_e", "K_WALL", originX + wallR, originZ, 4, false, force, () -> {
            buildWallStretchAndGate(world, originX + wallR, originZ - wallR + 3, originX + wallR, originZ + wallR - 3,
                    originX + wallR, originZ + 2, false, royalPal, rng.split());
            buildGrandGatehouse(world, originX + wallR, originZ + 2, false, royalPal, rng.split());
            placeRoadsideSignpost(world, originX + wallR + 4, originZ + 5,
                    "Королівський Тракт", "< Столиця Валленгард", "Провінційна Твердиня >", "Східний Шлях");
        });

        // 3. 4 Corner Bastion Towers of the Capital
        int[][] capCorners = {
                {originX - wallR, originZ - wallR},
                {originX + wallR - 4, originZ - wallR},
                {originX - wallR, originZ + wallR - 4},
                {originX + wallR - 4, originZ + wallR - 4}
        };
        for (int c = 0; c < capCorners.length; c++) {
            int cx = capCorners[c][0];
            int cz = capCorners[c][1];
            SplittableRandom cRng = rng.split();
            enqueueTask("cap_tower_" + c, "K_TOWER", cx + 2, cz + 2, 2, false, force,
                    () -> buildWallCornerTower(world, cx, cz, royalPal, cRng));
        }

        // 4. Grand Cobbled Capital Avenues connecting all 4 Gatehouses, Royal Plaza & District Ring
        enqueueTask("cap_avenues", "K_ROAD", originX, originZ, 4, false, force, () -> {
            // North-South & West-East main royal arteries
            drawAvenueLine(world, originX, originZ - wallR - 4, originX, originZ - 23, rng.split());
            drawAvenueLine(world, originX, originZ - 23, originX - 14, originZ - 23, rng.split());
            drawAvenueLine(world, originX - 14, originZ - 23, originX - 14, originZ + 2, rng.split());
            drawAvenueLine(world, originX + 14, originZ - 23, originX + 14, originZ + 2, rng.split());
            drawAvenueLine(world, originX, originZ + 12, originX, originZ + wallR + 4, rng.split());
            drawAvenueLine(world, originX - wallR - 4, originZ + 2, originX - 12, originZ + 2, rng.split());
            drawAvenueLine(world, originX + 12, originZ + 2, originX + wallR + 4, originZ + 2, rng.split());
            // Inner ring boulevard connecting all 12 Capital District buildings
            int ring = 32;
            drawAvenueLine(world, originX - ring, originZ - ring, originX + ring, originZ - ring, rng.split());
            drawAvenueLine(world, originX - ring, originZ + ring, originX + ring, originZ + ring, rng.split());
            drawAvenueLine(world, originX - ring, originZ - ring, originX - ring, originZ + ring, rng.split());
            drawAvenueLine(world, originX + ring, originZ - ring, originX + ring, originZ + ring, rng.split());
        });

        // 5. 12 Capital District Buildings inside the Capital walls:
        //    1 Grand Cathedral (CHAPEL), 1 Royal Plague Lazaretto (HOSPITAL), 1 Guild Forge (FORGE),
        //    1 Grand Tavern (TAVERN), 2 Garrison Watchtowers (WATCHTOWER), and 6 Burgher Houses (COTTAGE)
        int[][] capitalDistrictSlots = {
                {originX - 46, originZ - 46}, // 0: Grand Tavern (NW outer)
                {originX - 26, originZ - 44}, // 1: Burgher House #1 (NW inner)
                {originX - 46, originZ - 20}, // 2: Garrison Watchtower #1 (W-NW)
                {originX + 20, originZ - 46}, // 3: Guild Forge (NE inner)
                {originX + 38, originZ - 44}, // 4: Burgher House #2 (NE outer)
                {originX + 38, originZ - 20}, // 5: Burgher House #3 (E-NE)
                {originX - 46, originZ + 16}, // 6: Royal Plague Lazaretto (SW inner)
                {originX - 46, originZ + 38}, // 7: Burgher House #4 (SW outer)
                {originX - 24, originZ + 40}, // 8: Burgher House #5 (S-SW)
                {originX + 20, originZ + 16}, // 9: Grand Cathedral (SE inner)
                {originX + 40, originZ + 18}, // 10: Garrison Watchtower #2 (E-SE)
                {originX + 36, originZ + 40}  // 11: Burgher House #6 (SE outer)
        };
        BuildingRole[] capitalRoles = {
                BuildingRole.TAVERN,
                BuildingRole.COTTAGE,
                BuildingRole.WATCHTOWER,
                BuildingRole.FORGE,
                BuildingRole.COTTAGE,
                BuildingRole.COTTAGE,
                BuildingRole.HOSPITAL,
                BuildingRole.COTTAGE,
                BuildingRole.COTTAGE,
                BuildingRole.CHAPEL,
                BuildingRole.WATCHTOWER,
                BuildingRole.COTTAGE
        };
        for (int i = 0; i < capitalDistrictSlots.length; i++) {
            int bx = capitalDistrictSlots[i][0] + rng.nextInt(-2, 3);
            int bz = capitalDistrictSlots[i][1] + rng.nextInt(-2, 3);
            BuildingRole role = capitalRoles[i];
            Palette bPal = PALETTES[(i % 2 == 0) ? 0 : (i % PALETTES.length)];
            SplittableRandom bRng = rng.split();
            enqueueTask("cap_bld_" + i, "K_BLD", bx + 4, bz + 4, 2, false, force, () -> {
                Block ground = findGroundBlock(world, bx + 4, bz + 4, true);
                if (!ground.isLiquid()) {
                    buildBuilding(world, bx, bz, role, bPal, bRng);
                }
            });
        }

        // 6. 4 Outer Royal Windmills & Wheat Farmlands (capital_farm_0..3) ~85..105 blocks outside the Capital walls
        int[][] farmOffsets = {
                {-92, -88},
                {92, -88},
                {-92, 92},
                {92, 92}
        };
        for (int f = 0; f < farmOffsets.length; f++) {
            int fx = originX + farmOffsets[f][0] + rng.nextInt(-6, 7);
            int fz = originZ + farmOffsets[f][1] + rng.nextInt(-6, 7);
            int farmIdx = f;
            SplittableRandom fRng = rng.split();
            enqueueTask("capital_farm_" + f, "HAMLET", fx, fz, 3, true, force,
                    () -> buildOuterRoyalWindmillAndFarm(world, fx, fz, farmIdx, originX, originZ, fRng));
        }
    }

    private void buildRoyalCapitalHeart(World world, int ox, int oz, Palette pal, SplittableRandom rng) {
        // 1. Central Royal Citadel / Keep overlooking the Grand Royal Plaza
        buildBuilding(world, ox - 6, oz - 21, BuildingRole.CITADEL, pal, rng.split());

        // 2. Grand Paved Royal Plaza (23 x 20 blocks around center)
        int rawAvgY = computeAverageGroundY(world, ox - 10, oz - 6, 21, 19);
        int plazaY = Math.max(world.getSeaLevel() + 1, rawAvgY);
        for (int dx = -11; dx <= 11; dx++) {
            for (int dz = -6; dz <= 13; dz++) {
                int x = ox + dx;
                int z = oz + dz;
                int gy = findGroundBlock(world, x, z, true).getY();
                int targetY = Math.abs(gy - plazaY) <= 3 ? plazaY : (plazaY + (gy > plazaY ? 1 : -1));
                for (int y = targetY + 1; y <= targetY + 7; y++) {
                    world.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
                for (int y = targetY - 3; y <= targetY; y++) {
                    boolean border = Math.abs(dx) == 11 || dz == -6 || dz == 13;
                    Material floor = (y < targetY || border) ? pal.baseStone()
                            : switch (rng.nextInt(5)) {
                                case 0 -> pal.ruinedStone();
                                case 1 -> Material.COBBLESTONE;
                                case 2 -> Material.MOSSY_STONE_BRICKS;
                                default -> Material.STONE_BRICKS;
                            };
                    world.getBlockAt(x, y, z).setType(floor, false);
                }
            }
        }

        // Royal Red Carpet processional path from the Plaza to the Citadel entrance
        for (int dz = -9; dz <= 0; dz++) {
            int cy = findGroundBlock(world, ox, oz + dz, true).getY();
            world.getBlockAt(ox, cy + 1, oz + dz).setType(Material.RED_CARPET, false);
        }

        // 3. The Great Stone Well at (ox, plazaY, oz + 3)
        int wx = ox;
        int wz = oz + 3;
        int wy = findGroundBlock(world, wx, wz, true).getY();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) {
                    world.getBlockAt(wx + dx, wy + 1, wz + dz).setType(pal.baseStone(), false);
                } else {
                    world.getBlockAt(wx, wy, wz).setType(Material.WATER, false);
                    world.getBlockAt(wx, wy - 1, wz).setType(Material.WATER, false);
                    world.getBlockAt(wx, wy - 2, wz).setType(pal.baseStone(), false);
                }
            }
        }
        for (int h = 2; h <= 4; h++) {
            world.getBlockAt(wx - 1, wy + h, wz - 1).setType(Material.OAK_FENCE, false);
            world.getBlockAt(wx + 1, wy + h, wz - 1).setType(Material.OAK_FENCE, false);
            world.getBlockAt(wx - 1, wy + h, wz + 1).setType(Material.OAK_FENCE, false);
            world.getBlockAt(wx + 1, wy + h, wz + 1).setType(Material.OAK_FENCE, false);
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                world.getBlockAt(wx + dx, wy + 5, wz + dz).setType(pal.roofSlab(), false);
            }
        }
        world.getBlockAt(wx, wy + 4, wz).setType(Material.LANTERN, false);

        // 4. Royal Banners & Market Stalls on West side of the Grand Plaza
        for (int dx = -9; dx <= -5; dx++) {
            for (int dz = 2; dz <= 5; dz++) {
                Material canopy = ((dx + dz) & 1) == 0 ? Material.RED_WOOL : Material.YELLOW_WOOL;
                world.getBlockAt(ox + dx, plazaY + 4, oz + dz).setType(canopy, false);
            }
        }
        for (int h = 1; h <= 3; h++) {
            world.getBlockAt(ox - 9, plazaY + h, oz + 2).setType(Material.OAK_FENCE, false);
            world.getBlockAt(ox - 5, plazaY + h, oz + 2).setType(Material.OAK_FENCE, false);
            world.getBlockAt(ox - 9, plazaY + h, oz + 5).setType(Material.OAK_FENCE, false);
            world.getBlockAt(ox - 5, plazaY + h, oz + 5).setType(Material.OAK_FENCE, false);
        }
        Block marketBarrel = world.getBlockAt(ox - 8, plazaY + 1, oz + 3);
        marketBarrel.setType(Material.BARREL, false);
        lootManager.registerContainer(marketBarrel, LootChestManager.LootProfile.TAVERN);
        Block marketChest = world.getBlockAt(ox - 6, plazaY + 1, oz + 3);
        marketChest.setType(Material.CHEST, false);
        lootManager.registerContainer(marketChest, LootChestManager.LootProfile.CAMP);
        world.getBlockAt(ox - 7, plazaY + 1, oz + 4).setType(Material.HAY_BLOCK, false);

        // Tall Royal Banner Standard beside the Well
        for (int h = 1; h <= 5; h++) {
            world.getBlockAt(ox - 3, plazaY + h, oz - 2).setType(Material.SPRUCE_FENCE, false);
            if (h >= 3) {
                world.getBlockAt(ox - 2, plazaY + h, oz - 2).setType(h == 4 ? Material.GOLD_BLOCK : Material.RED_WOOL, false);
            }
        }

        // 5. Quarantine Sanctuary Tent & Cauldron Station on East side of the Grand Plaza
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                Material tentRoof = (Math.abs(dx) == 0 || Math.abs(dz) == 0) ? Material.RED_WOOL : Material.WHITE_WOOL;
                world.getBlockAt(ox + 7 + dx, plazaY + 4, oz - 2 + dz).setType(tentRoof, false);
            }
        }
        for (int h = 1; h <= 3; h++) {
            world.getBlockAt(ox + 5, plazaY + h, oz - 4).setType(Material.OAK_FENCE, false);
            world.getBlockAt(ox + 9, plazaY + h, oz - 4).setType(Material.OAK_FENCE, false);
            world.getBlockAt(ox + 5, plazaY + h, oz).setType(Material.OAK_FENCE, false);
            world.getBlockAt(ox + 9, plazaY + h, oz).setType(Material.OAK_FENCE, false);
        }
        placeBed(world, ox + 7, plazaY + 1, oz - 2, Material.RED_BED, BlockFace.NORTH);
        Block medBarrel = world.getBlockAt(ox + 8, plazaY + 1, oz - 3);
        medBarrel.setType(Material.BARREL, false);
        lootManager.registerContainer(medBarrel, LootChestManager.LootProfile.MEDICAL);

        world.getBlockAt(ox + 6, plazaY + 1, oz + 6).setType(Material.CAMPFIRE, false);
        Block cauldron = world.getBlockAt(ox + 6, plazaY + 2, oz + 6);
        cauldron.setType(Material.WATER_CAULDRON, false);
        if (cauldron.getBlockData() instanceof Levelled lvl) {
            lvl.setLevel(lvl.getMaximumLevel());
            cauldron.setBlockData(lvl, false);
        }
        world.getBlockAt(ox + 8, plazaY + 1, oz + 6).setType(Material.CRAFTING_TABLE, false);
        world.getBlockAt(ox + 8, plazaY + 1, oz + 7).setType(Material.SMOKER, false);

        // Plaza Lantern Posts
        for (int[] lp : new int[][]{{-9, -4}, {9, -4}, {-9, 10}, {9, 10}, {-4, 3}, {4, 3}}) {
            int ly = findGroundBlock(world, ox + lp[0], oz + lp[1], true).getY();
            world.getBlockAt(ox + lp[0], ly + 1, oz + lp[1]).setType(Material.OAK_FENCE, false);
            world.getBlockAt(ox + lp[0], ly + 2, oz + lp[1]).setType(Material.OAK_FENCE, false);
            world.getBlockAt(ox + lp[0], ly + 3, oz + lp[1]).setType(Material.LANTERN, false);
        }

        // Royal Decree & Survival Guide Sign
        Block signBlock = world.getBlockAt(ox + 2, plazaY + 1, oz - 1);
        signBlock.setType(Material.OAK_SIGN, false);
        if (signBlock.getState() instanceof Sign sign) {
            var side = sign.getSide(Side.FRONT);
            side.line(0, Component.text("ВАЛЛЕНГАРД"));
            side.line(1, Component.text("/craftguide"));
            side.line(2, Component.text("Дошка+ПКМ: барикада"));
            side.line(3, Component.text("!крик  /w шепіт"));
            sign.update(true, false);
        }

        world.getBlockAt(ox, plazaY + 1, oz).setType(Material.AIR, false);
        world.getBlockAt(ox, plazaY + 2, oz).setType(Material.AIR, false);
        world.setSpawnLocation(new Location(world, ox + 0.5, plazaY + 1.0, oz + 0.5));
    }

    private void buildGrandGatehouse(World world, int gateX, int gateZ, boolean horizontal, Palette pal, SplittableRandom rng) {
        int baseY = Math.max(world.getSeaLevel(), findGroundBlock(world, gateX, gateZ, true).getY());
        int[] towerOffsets = {-4, 4};
        for (int off : towerOffsets) {
            int tx = horizontal ? (gateX + off) : gateX;
            int tz = horizontal ? gateZ : (gateZ + off);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int bx = tx + dx;
                    int bz = tz + dz;
                    int surfY = findGroundBlock(world, bx, bz, true).getY();
                    for (int y = Math.min(surfY, baseY - 3); y <= baseY + 7; y++) {
                        boolean edge = Math.abs(dx) == 1 || Math.abs(dz) == 1;
                        Material m = (y <= baseY || edge) ? pal.baseStone() : pal.planks();
                        if (edge && y == baseY + 4 && (dx == 0 || dz == 0)) m = Material.IRON_BARS;
                        world.getBlockAt(bx, y, bz).setType(m, false);
                    }
                    if ((Math.abs(dx) + Math.abs(dz)) % 2 == 1) {
                        world.getBlockAt(bx, baseY + 8, bz).setType(pal.baseStone(), false);
                    }
                }
            }
            world.getBlockAt(tx, baseY + 8, tz).setType(Material.OAK_FENCE, false);
            world.getBlockAt(tx, baseY + 9, tz).setType(pal.bannerWool(), false);
            world.getBlockAt(tx, baseY + 5, tz + (horizontal ? (gateZ < 0 ? -2 : 2) : 0)).setType(Material.LANTERN, false);
        }

        // Upper Gatehouse Walk & Portcullis Arch
        for (int span = -2; span <= 2; span++) {
            int gx = horizontal ? (gateX + span) : gateX;
            int gz = horizontal ? gateZ : (gateZ + span);
            world.getBlockAt(gx, baseY + 5, gz).setType(pal.baseStone(), false);
            world.getBlockAt(gx, baseY + 6, gz).setType(pal.planks(), false);
            world.getBlockAt(gx, baseY + 7, gz).setType(span % 2 == 0 ? pal.baseStone() : Material.AIR, false);
            if (Math.abs(span) <= 1) {
                world.getBlockAt(gx, baseY + 4, gz).setType(Material.IRON_BARS, false);
            }
        }
    }

    private void buildOuterRoyalWindmillAndFarm(World world, int fx, int fz, int farmIdx,
                                                int originX, int originZ, SplittableRandom rng) {
        int[] spot = findDryFlatSpot(world, fx, fz, 22, 12);
        if (spot == null) return;
        int wx = spot[0];
        int wz = spot[1];
        int baseY = computeAverageGroundY(world, wx - 4, wz - 4, 9, 9);
        if (baseY <= world.getSeaLevel()) return;
        Palette pal = PALETTES[farmIdx % PALETTES.length];

        // 1. Royal Windmill Tower (7x7 stone base + timber upper body + 4 wool sails)
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (Math.abs(dx) == 3 && Math.abs(dz) == 3) continue; // Octagonal-like corners
                int x = wx + dx;
                int z = wz + dz;
                int surf = findGroundBlock(world, x, z, true).getY();
                for (int y = Math.min(surf, baseY - 3); y <= baseY; y++) {
                    world.getBlockAt(x, y, z).setType(pal.baseStone(), false);
                }
                boolean edge = Math.abs(dx) == 3 || Math.abs(dz) == 3 || (Math.abs(dx) == 2 && Math.abs(dz) == 2);
                for (int h = 1; h <= 10; h++) {
                    Material m;
                    if (!edge) {
                        m = (h == 5) ? pal.planks() : Material.AIR;
                    } else if (h <= 4) {
                        m = (rng.nextInt(5) == 0) ? pal.ruinedStone() : pal.baseStone();
                    } else {
                        m = (h % 3 == 0) ? pal.timberLog() : pal.upperWall();
                    }
                    world.getBlockAt(x, baseY + h, z).setType(m, false);
                }
                world.getBlockAt(x, baseY + 11, z).setType(pal.roofSlab(), false);
            }
        }
        // Windmill entrance & interior millstones/hay/loot
        world.getBlockAt(wx, baseY + 1, wz + 3).setType(Material.AIR, false);
        world.getBlockAt(wx, baseY + 2, wz + 3).setType(Material.AIR, false);
        world.getBlockAt(wx, baseY + 1, wz).setType(Material.STONECUTTER, false);
        world.getBlockAt(wx - 1, baseY + 1, wz - 1).setType(Material.HAY_BLOCK, false);
        world.getBlockAt(wx - 1, baseY + 2, wz - 1).setType(Material.HAY_BLOCK, false);
        Block millBarrel = world.getBlockAt(wx + 1, baseY + 1, wz - 1);
        millBarrel.setType(Material.BARREL, false);
        lootManager.registerContainer(millBarrel, LootChestManager.LootProfile.CAMP);

        // Windmill 4 Grand Blades / Sails on the South face (wz + 4)
        int hubY = baseY + 8;
        int hubZ = wz + 4;
        world.getBlockAt(wx, hubY, wz + 3).setType(pal.timberLog(), false);
        world.getBlockAt(wx, hubY, hubZ).setType(pal.timberLog(), false);
        for (int arm = 1; arm <= 5; arm++) {
            // Vertical arms
            world.getBlockAt(wx, hubY + arm, hubZ).setType(Material.OAK_FENCE, false);
            world.getBlockAt(wx + 1, hubY + arm, hubZ).setType(Material.WHITE_WOOL, false);
            world.getBlockAt(wx, hubY - arm, hubZ).setType(Material.OAK_FENCE, false);
            world.getBlockAt(wx - 1, hubY - arm, hubZ).setType(Material.WHITE_WOOL, false);
            // Horizontal arms
            world.getBlockAt(wx + arm, hubY, hubZ).setType(Material.OAK_FENCE, false);
            world.getBlockAt(wx + arm, hubY - 1, hubZ).setType(Material.WHITE_WOOL, false);
            world.getBlockAt(wx - arm, hubY, hubZ).setType(Material.OAK_FENCE, false);
            world.getBlockAt(wx - arm, hubY + 1, hubZ).setType(Material.WHITE_WOOL, false);
        }

        // 2. Fenced Wheat Farmlands & Haystacks beside the Windmill
        int fieldOx = wx + 6;
        int fieldOz = wz - 5;
        int fieldY = computeAverageGroundY(world, fieldOx, fieldOz, 11, 11);
        for (int dx = 0; dx <= 10; dx++) {
            for (int dz = 0; dz <= 10; dz++) {
                int x = fieldOx + dx;
                int z = fieldOz + dz;
                int surf = findGroundBlock(world, x, z, true).getY();
                for (int y = Math.min(surf, fieldY - 2); y < fieldY; y++) {
                    world.getBlockAt(x, y, z).setType(Material.DIRT, false);
                }
                for (int y = fieldY + 1; y <= fieldY + 4; y++) {
                    world.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
                boolean border = dx == 0 || dx == 10 || dz == 0 || dz == 10;
                if (border) {
                    world.getBlockAt(x, fieldY, z).setType(Material.COARSE_DIRT, false);
                    if (dx != 5 || dz != 0) {
                        world.getBlockAt(x, fieldY + 1, z).setType(Material.OAK_FENCE, false);
                    }
                } else if (dx == 5 && dz >= 2 && dz <= 8) {
                    world.getBlockAt(x, fieldY, z).setType(Material.WATER, false);
                } else if (dx >= 7 && dz >= 7) {
                    world.getBlockAt(x, fieldY, z).setType(Material.COARSE_DIRT, false);
                    world.getBlockAt(x, fieldY + 1, z).setType(Material.HAY_BLOCK, false);
                    if (dx == 8 && dz == 8) {
                        world.getBlockAt(x, fieldY + 2, z).setType(Material.HAY_BLOCK, false);
                    }
                } else {
                    world.getBlockAt(x, fieldY, z).setType(Material.FARMLAND, false);
                    world.getBlockAt(x, fieldY + 1, z).setType(
                            rng.nextInt(4) == 0 ? Material.HAY_BLOCK : Material.WHEAT, false);
                }
            }
        }

        // 3. Miller's Cottage & Cobbled Path back toward the Capital
        buildBuilding(world, wx - 13, wz - 3, BuildingRole.COTTAGE, pal, rng.split());
        placeRoadsideSignpost(world, wx, wz + 5,
                "Королівський Млин", "Хлібні Поля #" + (farmIdx + 1), "< Столиця Валленгард", "Маєток Мельника");

        int capGateX = originX + (wx < originX ? -64 : 64);
        int capGateZ = originZ + 2;
        drawAvenueLine(world, wx, wz + 4, capGateX, capGateZ, rng.split());
    }

    private void placeRoadsideSignpost(World world, int x, int z, String line0, String line1, String line2, String line3) {
        Block ground = findGroundBlock(world, x, z, true);
        if (ground.isLiquid()) return;
        int y = ground.getY();
        world.getBlockAt(x, y, z).setType(Material.COBBLESTONE, false);
        world.getBlockAt(x, y + 1, z).setType(Material.OAK_FENCE, false);
        world.getBlockAt(x, y + 2, z).setType(Material.LANTERN, false);

        Block signBlock = world.getBlockAt(x + 1, y + 1, z);
        signBlock.setType(Material.OAK_SIGN, false);
        if (signBlock.getState() instanceof Sign sign) {
            var side = sign.getSide(Side.FRONT);
            side.line(0, Component.text(line0));
            side.line(1, Component.text(line1));
            side.line(2, Component.text(line2));
            side.line(3, Component.text(line3));
            sign.update(true, false);
        }
    }

    // ==================== 4 DUCAL PROVINCIAL FORTRESSES (kingdom_0..3, wallR = 44) ====================

    private void scheduleKingdomProbe(World world, int kIdx, double angle, int dist,
                                      int originX, int originZ, int attempt,
                                      SplittableRandom rng, boolean force) {
        String kingdomKey = "kingdom_" + kIdx;
        if (!force && completedPois.contains(kingdomKey)) return;

        int probeX = originX + (int) Math.round(Math.cos(angle) * dist);
        int probeZ = originZ + (int) Math.round(Math.sin(angle) * dist);
        int half = (int) (cfg.borderDiameter / 2.0) - 180;
        probeX = Math.max(originX - half, Math.min(originX + half, probeX));
        probeZ = Math.max(originZ - half, Math.min(originZ + half, probeZ));

        int px = probeX;
        int pz = probeZ;
        // Stage 1: Fast 1-chunk ocean skip check
        enqueuePriorityTask(kingdomKey + "_fast_" + attempt, "KINGDOM_FAST", px, pz, 0, false, true, () -> {
            Block center = findGroundBlock(world, px, pz, true);
            if (center.isLiquid() || center.getY() <= world.getSeaLevel() + 1) {
                if (attempt < 24) {
                    double nextAngle = angle + 0.42;
                    int nextDist = Math.max(460, Math.min(half - 160, 520 + ((attempt * 135) % 680)));
                    scheduleKingdomProbe(world, kIdx, nextAngle, nextDist, originX, originZ, attempt + 1, rng.split(), force);
                }
                return;
            }
            // Stage 2: Center chunk is dry! Load 5x5 chunks (chunkRadius = 2) and verify plateau
            enqueuePriorityTask(kingdomKey + "_probe_" + attempt, "KINGDOM_PROBE", px, pz, 2, false, true, () -> {
                int[] best = evaluateDrySite(world, px, pz, 24, 2);
                if (best == null && attempt < 24) {
                    double nextAngle = angle + 0.42;
                    int nextDist = Math.max(460, Math.min(half - 160, 520 + ((attempt * 135) % 680)));
                    scheduleKingdomProbe(world, kIdx, nextAngle, nextDist, originX, originZ, attempt + 1, rng.split(), force);
                    return;
                }
                if (best == null) {
                    logger.warning("[WorldGen] Пропущено Твердиню #" + (kIdx + 1) + " через океанічний сектор.");
                    return;
                }
                buildKingdomAndQueueComponents(world, kIdx, best[0], best[1], originX, originZ, rng.split(), force);
            });
        });
    }

    private int[] evaluateDrySite(World world, int cx, int cz, int checkRadius, int maxAllowedWaterHits) {
        int sea = world.getSeaLevel();
        int step = Math.max(8, checkRadius / 2);
        int bestScore = Integer.MAX_VALUE;
        int bestX = cx;
        int bestZ = cz;

        for (int ox = -8; ox <= 8; ox += 8) {
            for (int oz = -8; oz <= 8; oz += 8) {
                int candX = cx + ox;
                int candZ = cz + oz;
                Block centerB = findGroundBlock(world, candX, candZ, true);
                if (centerB.isLiquid() || centerB.getY() <= sea + 1) continue;

                int waterHits = 0;
                int rockHits = 0;
                int minY = Integer.MAX_VALUE;
                int maxY = Integer.MIN_VALUE;

                for (int sx = -checkRadius; sx <= checkRadius; sx += step) {
                    for (int sz = -checkRadius; sz <= checkRadius; sz += step) {
                        Block b = findGroundBlock(world, candX + sx, candZ + sz, true);
                        if (b.isLiquid() || b.getY() <= sea) {
                            waterHits++;
                        } else {
                            if (NATURAL_ROCKS.contains(b.getType())) rockHits++;
                            minY = Math.min(minY, b.getY());
                            maxY = Math.max(maxY, b.getY());
                        }
                    }
                }
                if (waterHits > maxAllowedWaterHits || minY == Integer.MAX_VALUE) continue;
                int relief = maxY - minY;
                if (relief > 26 || maxY > 125) continue;

                int score = waterHits * 80 + rockHits * 8 + relief * 4;
                if (score < bestScore) {
                    bestScore = score;
                    bestX = candX;
                    bestZ = candZ;
                }
            }
        }
        return bestScore < Integer.MAX_VALUE ? new int[]{bestX, bestZ} : null;
    }

    private void buildKingdomAndQueueComponents(World world, int kIdx, int kx, int kz,
                                                int originX, int originZ, SplittableRandom rng, boolean force) {
        Palette pal = PALETTES[kIdx % PALETTES.length];
        int wallR = 44;

        // Core Ducal Citadel + Central Plaza + Well
        buildKingdomHeart(world, kx, kz, pal, rng.split());
        Block centerSurf = findGroundBlock(world, kx, kz + 2, true);
        db.insertPoi(new DatabaseManager.PoiRecord("kingdom_" + kIdx, "KINGDOM", world.getName(), kx, centerSurf.getY(), kz, wallR));
        completedPois.add("kingdom_" + kIdx);
        logger.info("[WorldGen] Герцогська Провінційна Твердиня #" + (kIdx + 1) + " закладена біля X:" + kx + " Y:" + centerSurf.getY() + " Z:" + kz);

        // 4 Perimeter Walls & Gates with Signposts
        enqueueTask("k" + kIdx + "_wall_n", "K_WALL", kx, kz - wallR, 3, false, force, () -> {
            buildWallStretchAndGate(world, kx - wallR + 3, kz - wallR, kx + wallR - 3, kz - wallR, kx, kz - wallR, true, pal, rng.split());
            placeRoadsideSignpost(world, kx + 3, kz - wallR - 3,
                    "Королівський Тракт", "< Столиця Валленгард", "Твердиня #" + (kIdx + 1), "Північна Брама");
        });
        enqueueTask("k" + kIdx + "_wall_s", "K_WALL", kx, kz + wallR, 3, false, force, () -> {
            buildWallStretchAndGate(world, kx - wallR + 3, kz + wallR, kx + wallR - 3, kz + wallR, kx, kz + wallR, true, pal, rng.split());
            placeRoadsideSignpost(world, kx + 3, kz + wallR + 3,
                    "Королівський Тракт", "< Столиця Валленгард", "Твердиня #" + (kIdx + 1), "Південна Брама");
        });
        enqueueTask("k" + kIdx + "_wall_w", "K_WALL", kx - wallR, kz, 3, false, force, () -> {
            buildWallStretchAndGate(world, kx - wallR, kz - wallR + 3, kx - wallR, kz + wallR - 3, kx - wallR, kz + 2, false, pal, rng.split());
            placeRoadsideSignpost(world, kx - wallR - 3, kz + 5,
                    "Королівський Тракт", "< Столиця Валленгард", "Твердиня #" + (kIdx + 1), "Західна Брама");
        });
        enqueueTask("k" + kIdx + "_wall_e", "K_WALL", kx + wallR, kz, 3, false, force, () -> {
            buildWallStretchAndGate(world, kx + wallR, kz - wallR + 3, kx + wallR, kz + wallR - 3, kx + wallR, kz + 2, false, pal, rng.split());
            placeRoadsideSignpost(world, kx + wallR + 3, kz + 5,
                    "Королівський Тракт", "< Столиця Валленгард", "Твердиня #" + (kIdx + 1), "Східна Брама");
        });

        int[][] corners = {
                {kx - wallR, kz - wallR}, {kx + wallR - 4, kz - wallR},
                {kx - wallR, kz + wallR - 4}, {kx + wallR - 4, kz + wallR - 4}
        };
        for (int c = 0; c < corners.length; c++) {
            int cx = corners[c][0];
            int cz = corners[c][1];
            SplittableRandom cRng = rng.split();
            enqueueTask("k" + kIdx + "_tower_" + c, "K_TOWER", cx + 2, cz + 2, 2, false, force,
                    () -> buildWallCornerTower(world, cx, cz, pal, cRng));
        }

        // Main stone-cobbled avenues linking the 4 Fortress gates around Citadel & Central Plaza
        enqueueTask("k" + kIdx + "_ave_ns", "K_ROAD", kx, kz, 3, false, force, () -> {
            drawAvenueLine(world, kx, kz - wallR + 1, kx, kz - 20, rng.split());
            drawAvenueLine(world, kx, kz - 20, kx - 10, kz - 20, rng.split());
            drawAvenueLine(world, kx - 10, kz - 20, kx - 10, kz + 2, rng.split());
            drawAvenueLine(world, kx, kz + 9, kx, kz + wallR - 1, rng.split());
            drawAvenueLine(world, kx - wallR + 1, kz + 2, kx - 7, kz + 2, rng.split());
            drawAvenueLine(world, kx + 7, kz + 2, kx + wallR - 1, kz + 2, rng.split());
        });

        // 8 Distinct District Buildings in NW/NE/SW/SE quadrants inside the walls
        int[][] districtSlots = {
                {kx - 28, kz - 28, 0}, // NW: Tavern
                {kx - 25, kz - 14, 1}, // NW2: Cottage
                {kx + 16, kz - 28, 2}, // NE: Forge
                {kx + 18, kz - 14, 1}, // NE2: Cottage
                {kx - 28, kz + 14, 3}, // SW: Hospital
                {kx - 24, kz + 27, 4}, // SW2: Watchtower
                {kx + 16, kz + 14, 5}, // SE: Chapel
                {kx + 17, kz + 28, 1}  // SE2: Cottage
        };
        BuildingRole[] slotRoles = {
                BuildingRole.TAVERN, BuildingRole.COTTAGE, BuildingRole.FORGE, BuildingRole.COTTAGE,
                BuildingRole.HOSPITAL, BuildingRole.WATCHTOWER, BuildingRole.CHAPEL, BuildingRole.COTTAGE
        };
        for (int i = 0; i < districtSlots.length; i++) {
            int bx = districtSlots[i][0] + rng.nextInt(-2, 3);
            int bz = districtSlots[i][1] + rng.nextInt(-2, 3);
            BuildingRole role = slotRoles[i];
            SplittableRandom bRng = rng.split();
            enqueueTask("k" + kIdx + "_b_" + i, "K_BLD", bx + 4, bz + 4, 2, false, force, () -> {
                Block ground = findGroundBlock(world, bx + 4, bz + 4, true);
                if (!ground.isLiquid()) {
                    buildBuilding(world, bx, bz, role, pal, bRng);
                }
            });
        }

        // Link Ducal Fortress gate directly back to the closest Grand Gatehouse of Capital Vallengard (originX +- 68, originZ +- 68)
        int[][] fortressGates = {
                {kx, kz - wallR - 4}, {kx, kz + wallR + 4},
                {kx - wallR - 4, kz + 2}, {kx + wallR + 4, kz + 2}
        };
        int[] bestFortressGate = fortressGates[0];
        double minFortD = Double.MAX_VALUE;
        for (int[] g : fortressGates) {
            double d = Math.hypot(g[0] - originX, g[1] - originZ);
            if (d < minFortD) {
                minFortD = d;
                bestFortressGate = g;
            }
        }

        int[][] capitalGates = {
                {originX, originZ - 68}, {originX, originZ + 68},
                {originX - 68, originZ + 2}, {originX + 68, originZ + 2}
        };
        int[] bestCapGate = capitalGates[0];
        double minCapD = Double.MAX_VALUE;
        for (int[] cg : capitalGates) {
            double d = Math.hypot(bestFortressGate[0] - cg[0], bestFortressGate[1] - cg[1]);
            if (d < minCapD) {
                minCapD = d;
                bestCapGate = cg;
            }
        }

        RoadTracerState tracer = new RoadTracerState(
                "road_k" + kIdx, bestCapGate[0], bestCapGate[1], bestFortressGate[0], bestFortressGate[1], rng.split());
        enqueueNextRoadStep(world, tracer);
    }

    private void enqueueTask(String key, String type, int x, int z, int chunkRadius, boolean persistPoi, boolean force, Runnable action) {
        if (!force && completedPois.contains(key)) return;
        queue.add(new PlannedTask(key, type, x, z, chunkRadius, persistPoi, action));
    }

    private void enqueuePriorityTask(String key, String type, int x, int z, int chunkRadius, boolean persistPoi, boolean force, Runnable action) {
        if (!force && completedPois.contains(key)) return;
        ((ArrayDeque<PlannedTask>) queue).addFirst(new PlannedTask(key, type, x, z, chunkRadius, persistPoi, action));
    }

    private void startQueueProcessor(World world) {
        if (processing || queue.isEmpty()) return;
        processing = true;
        processNextTask(world);
    }

    private void processNextTask(World world) {
        PlannedTask task = queue.poll();
        if (task == null) {
            processing = false;
            logger.info("[WorldGen] Генерація Єдиного Королівства Валленгард (Столиця, твердині, маєтки, тракти) завершена! (Виконано вузлів: " + processedCount + ")");
            return;
        }

        int baseCx = task.cx() >> 4;
        int baseCz = task.cz() >> 4;
        int rad = task.chunkRadius();
        int side = rad * 2 + 1;
        List<CompletableFuture<Chunk>> futures = new ArrayList<>(side * side);
        for (int dx = -rad; dx <= rad; dx++) {
            for (int dz = -rad; dz <= rad; dz++) {
                futures.add(world.getChunkAtAsync(baseCx + dx, baseCz + dz, true));
            }
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).whenComplete((v, ex) ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    try {
                        task.action().run();
                        if (task.persistPoi()) {
                            int y = findGroundBlock(world, task.cx(), task.cz(), true).getY();
                            db.insertPoi(new DatabaseManager.PoiRecord(task.key(), task.type(), world.getName(), task.cx(), y, task.cz(), 28));
                            completedPois.add(task.key());
                        }
                    } catch (Exception err) {
                        logger.warning("[WorldGen] Помилка генерації " + task.key() + ": " + err.getMessage());
                    }
                    processedCount++;
                    if (processedCount % 25 == 0) {
                        logger.info("[WorldGen] Прогрес: " + processedCount + " (в черзі ще " + queue.size() + ")");
                    }
                    Bukkit.getScheduler().runTaskLater(plugin, () -> processNextTask(world), 2L);
                })
        );
    }

    // ==================== KINGDOM CITADEL, PLAZA, WALLS & GATES ====================

    private void buildKingdomHeart(World world, int kx, int kz, Palette pal, SplittableRandom rng) {
        // 1. Central Citadel / Keep north of the square
        buildBuilding(world, kx - 6, kz - 17, BuildingRole.CITADEL, pal, rng.split());

        // 2. Central Cobbled Plaza (radius 7)
        int plazaY = computeAverageGroundY(world, kx - 5, kz - 2, 11, 11);
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -4; dz <= 8; dz++) {
                int x = kx + dx;
                int z = kz + dz;
                int gy = findGroundBlock(world, x, z, true).getY();
                int targetY = Math.abs(gy - plazaY) <= 3 ? plazaY : (plazaY + (gy > plazaY ? 1 : -1));
                for (int y = targetY + 1; y <= targetY + 6; y++) {
                    world.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
                for (int y = targetY - 3; y <= targetY; y++) {
                    Material floor = (y < targetY) ? pal.baseStone()
                            : switch (rng.nextInt(4)) {
                                case 0 -> pal.ruinedStone();
                                case 1 -> Material.COBBLESTONE;
                                case 2 -> Material.GRAVEL;
                                default -> Material.STONE_BRICKS;
                            };
                    world.getBlockAt(x, y, z).setType(floor, false);
                }
            }
        }

        // 3. Stone Well at center (kx, plazaY, kz + 2)
        int wx = kx;
        int wz = kz + 2;
        int wy = findGroundBlock(world, wx, wz, true).getY();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                boolean rim = (dx != 0 || dz != 0);
                if (rim) {
                    world.getBlockAt(wx + dx, wy + 1, wz + dz).setType(pal.baseStone(), false);
                } else {
                    world.getBlockAt(wx, wy, wz).setType(Material.WATER, false);
                    world.getBlockAt(wx, wy - 1, wz).setType(Material.WATER, false);
                    world.getBlockAt(wx, wy - 2, wz).setType(pal.baseStone(), false);
                }
            }
        }
        for (int h = 2; h <= 4; h++) {
            world.getBlockAt(wx - 1, wy + h, wz - 1).setType(Material.OAK_FENCE, false);
            world.getBlockAt(wx + 1, wy + h, wz + 1).setType(Material.OAK_FENCE, false);
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                world.getBlockAt(wx + dx, wy + 4, wz + dz).setType(pal.roofSlab(), false);
            }
        }

        // Market stall & corner plaza lanterns
        for (int[] lp : new int[][]{{-5, -3}, {5, -3}, {-5, 7}, {5, 7}}) {
            int ly = findGroundBlock(world, kx + lp[0], kz + lp[1], true).getY();
            world.getBlockAt(kx + lp[0], ly + 1, kz + lp[1]).setType(Material.OAK_FENCE, false);
            world.getBlockAt(kx + lp[0], ly + 2, kz + lp[1]).setType(Material.OAK_FENCE, false);
            world.getBlockAt(kx + lp[0], ly + 3, kz + lp[1]).setType(Material.LANTERN, false);
        }
        Block stallCrate = world.getBlockAt(kx + 4, plazaY + 1, kz);
        stallCrate.setType(Material.BARREL, false);
        lootManager.registerContainer(stallCrate, LootChestManager.LootProfile.TAVERN);
    }

    private void buildWallStretchAndGate(World world, int x1, int z1, int x2, int z2,
                                         int gateX, int gateZ, boolean horizontal,
                                         Palette pal, SplittableRandom rng) {
        int minX = Math.min(x1, x2);
        int maxX = Math.max(x1, x2);
        int minZ = Math.min(z1, z2);
        int maxZ = Math.max(z1, z2);

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                Block surf = findGroundBlock(world, x, z, true);
                if (surf.isLiquid() && surf.getY() < world.getSeaLevel() - 5) continue;
                int baseY = Math.max(world.getSeaLevel(), surf.getY());

                int distGate = horizontal ? Math.abs(x - gateX) : Math.abs(z - gateZ);
                if (distGate <= 2) {
                    // Open medieval archway gate with broken portcullis bars
                    for (int h = 1; h <= 4; h++) {
                        world.getBlockAt(x, baseY + h, z).setType(Material.AIR, false);
                    }
                    world.getBlockAt(x, baseY, z).setType(Material.COBBLESTONE, false);
                    if (distGate == 2) {
                        for (int h = 1; h <= 6; h++) {
                            world.getBlockAt(x, baseY + h, z).setType(pal.timberLog(), false);
                        }
                    } else {
                        world.getBlockAt(x, baseY + 5, z).setType(pal.baseStone(), false);
                        world.getBlockAt(x, baseY + 6, z).setType(pal.roofSlab(), false);
                        if (rng.nextInt(100) < 45) {
                            world.getBlockAt(x, baseY + 4, z).setType(Material.IRON_BARS, false);
                        }
                    }
                    if (distGate == 1 && rng.nextInt(100) < 40) {
                        world.getBlockAt(x, baseY + 1, z).setType(Material.SPRUCE_FENCE, false);
                    }
                    continue;
                }

                // Foundation into terrain + 4-5 block ruined curtain wall
                for (int y = baseY - 3; y <= baseY; y++) {
                    world.getBlockAt(x, y, z).setType(pal.baseStone(), false);
                }
                boolean breached = rng.nextInt(100) < 11;
                int wallH = breached ? 1 + rng.nextInt(2) : 4;
                for (int h = 1; h <= wallH; h++) {
                    Material m = (rng.nextInt(5) == 0) ? pal.ruinedStone() : pal.baseStone();
                    world.getBlockAt(x, baseY + h, z).setType(m, false);
                }
                if (!breached && ((x + z) & 1) == 0) {
                    world.getBlockAt(x, baseY + wallH + 1, z).setType(pal.baseStone(), false);
                } else {
                    world.getBlockAt(x, baseY + wallH + 1, z).setType(Material.AIR, false);
                }
            }
        }
    }

    private void buildWallCornerTower(World world, int ox, int oz, Palette pal, SplittableRandom rng) {
        int baseY = computeAverageGroundY(world, ox, oz, 5, 5);
        for (int dx = 0; dx < 5; dx++) {
            for (int dz = 0; dz < 5; dz++) {
                boolean edge = dx == 0 || dx == 4 || dz == 0 || dz == 4;
                int surf = findGroundBlock(world, ox + dx, oz + dz, true).getY();
                for (int y = Math.min(surf, baseY - 3); y <= baseY; y++) {
                    world.getBlockAt(ox + dx, y, oz + dz).setType(pal.baseStone(), false);
                }
                for (int h = 1; h <= 8; h++) {
                    Material m = edge ? (h % 3 == 0 ? pal.timberLog() : (rng.nextInt(5) == 0 ? pal.ruinedStone() : pal.baseStone()))
                            : (h == 4 ? pal.planks() : Material.AIR);
                    if (edge && (h == 3 || h == 6) && (dx == 2 || dz == 2)) m = Material.IRON_BARS;
                    world.getBlockAt(ox + dx, baseY + h, oz + dz).setType(m, false);
                }
                world.getBlockAt(ox + dx, baseY + 9, oz + dz).setType(pal.planks(), false);
                if (edge && (dx + dz) % 2 == 0) {
                    world.getBlockAt(ox + dx, baseY + 10, oz + dz).setType(pal.baseStone(), false);
                }
            }
        }
        for (int h = 1; h <= 9; h++) {
            Block lad = world.getBlockAt(ox + 1, baseY + h, oz + 1);
            lad.setType(Material.LADDER, false);
            if (lad.getBlockData() instanceof Directional dir) {
                dir.setFacing(BlockFace.SOUTH);
                lad.setBlockData(dir, false);
            }
        }
        world.getBlockAt(ox + 2, baseY + 10, oz + 2).setType(pal.bannerWool(), false);
        Block crate = world.getBlockAt(ox + 3, baseY + 1, oz + 3);
        crate.setType(Material.BARREL, false);
        lootManager.registerContainer(crate, LootChestManager.LootProfile.ARMORY);
    }

    private void drawAvenueLine(World world, int x1, int z1, int x2, int z2, SplittableRandom rng) {
        double dist = Math.hypot(x2 - x1, z2 - z1);
        int steps = (int) Math.ceil(dist / 0.7);
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / Math.max(1, steps);
            int cx = (int) Math.round(x1 + (x2 - x1) * t);
            int cz = (int) Math.round(z1 + (z2 - z1) * t);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (Math.abs(dx) == 1 && Math.abs(dz) == 1 && rng.nextBoolean()) continue;
                    int bx = cx + dx;
                    int bz = cz + dz;
                    Block surf = findGroundBlock(world, bx, bz, true);
                    if (surf.isLiquid() || BUILT_STRUCT_MATS.contains(surf.getType())) continue;
                    Material mat = switch (rng.nextInt(4)) {
                        case 0 -> Material.COBBLESTONE;
                        case 1 -> Material.MOSSY_COBBLESTONE;
                        case 2 -> Material.GRAVEL;
                        default -> Material.COARSE_DIRT;
                    };
                    surf.setType(mat, false);
                    clearFoliageAbove(world, bx, surf.getY(), bz, false);
                }
            }
        }
    }

    // ==================== RICH PROVINCIAL ESTATES, HAMLETS, MINES, MILLS & CAMPS ====================

    private void buildHamletOrTower(World world, int cx, int cz, int idx, SplittableRandom rng) {
        int[] plot = findDryFlatSpot(world, cx, cz, 20, 10);
        if (plot == null) return;
        int ox = plot[0];
        int oz = plot[1];
        Palette pal = PALETTES[rng.nextInt(PALETTES.length)];

        switch (idx % 6) {
            case 0 -> {
                // Vassal Hamlet: Burgher Cottage + Forge/Cottage + Small Crop Patch + Signpost
                buildBuilding(world, ox, oz, BuildingRole.COTTAGE, pal, rng.split());
                placeRoadsideSignpost(world, ox - 2, oz + 4,
                        "Васальний Хутір", "Королівство Валленгард", "Провінційний Маєток", "Селище #" + (idx + 1));
                int[] sub = findDryFlatSpot(world, ox + 13, oz + 2, 6, 8);
                if (sub != null) {
                    buildBuilding(world, sub[0], sub[1], rng.nextBoolean() ? BuildingRole.FORGE : BuildingRole.COTTAGE, pal, rng.split());
                    drawAvenueLine(world, ox + 4, oz + 4, sub[0] + 4, sub[1] + 4, rng.split());
                }
            }
            case 1 -> {
                // Abbey Chapel + Plague Graveyard with Mossy Headstones & Crypt Chest
                buildBuilding(world, ox, oz, BuildingRole.CHAPEL, pal, rng.split());
                buildPlagueGraveyard(world, ox + 11, oz + 1, rng.split());
                drawAvenueLine(world, ox + 4, oz + 7, ox + 14, oz + 4, rng.split());
            }
            case 2 -> {
                // Roadside Coaching Inn (Tavern + Timber Stable + Hay & Water Trough + Signpost)
                buildBuilding(world, ox, oz, BuildingRole.TAVERN, pal, rng.split());
                buildCoachingInnStables(world, ox + 10, oz + 1, pal, rng.split());
                placeRoadsideSignpost(world, ox - 2, oz + 6,
                        "Постоялий Двір", "Королівський Тракт", "Таверна і Стайні", "Відпочинок Подорожніх");
            }
            case 3 -> {
                // Royal Lumber Mill Estate (Sawmill Workshop + Log Piles + Stonecutter Saw + Campfire)
                buildBuilding(world, ox, oz, BuildingRole.COTTAGE, pal, rng.split());
                buildLumberMillYard(world, ox + 10, oz + 2, rng.split());
                placeRoadsideSignpost(world, ox - 2, oz + 5,
                        "Королівська Лісопильня", "Заготівля Деревини", "Валленгардський Ліс", "Дільниця #" + (idx + 1));
            }
            case 4 -> {
                // Abandoned Royal Mine Entrance (Stone Brick Arch + Rails + Lanterns + Armory/Camp Loot + Miner Shack)
                buildAbandonedMineEntrance(world, ox, oz, pal, rng.split());
                int[] sub = findDryFlatSpot(world, ox + 11, oz + 2, 6, 7);
                if (sub != null) {
                    buildBuilding(world, sub[0], sub[1], BuildingRole.FORGE, pal, rng.split());
                    drawAvenueLine(world, ox + 3, oz + 5, sub[0] + 3, sub[1] + 3, rng.split());
                }
            }
            default -> {
                // Provincial Garrison Watchtower & Plague Lazaretto
                buildBuilding(world, ox, oz, BuildingRole.WATCHTOWER, pal, rng.split());
                int[] sub = findDryFlatSpot(world, ox - 12, oz + 2, 6, 8);
                if (sub != null) {
                    buildBuilding(world, sub[0], sub[1], BuildingRole.HOSPITAL, pal, rng.split());
                    drawAvenueLine(world, ox + 3, oz + 3, sub[0] + 4, sub[1] + 4, rng.split());
                }
            }
        }
    }

    private void buildSmallPlagueCamp(World world, int cx, int cz, int idx, SplittableRandom rng) {
        int[] spot = findDryFlatSpot(world, cx, cz, 16, 6);
        if (spot == null) return;
        int x = spot[0];
        int z = spot[1];
        int y = findGroundBlock(world, x, z, true).getY();

        switch (idx % 4) {
            case 0 -> {
                // Plague Quarantine Camp (Medical Tent + Bed + Cauldron + Campfire + Loot)
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        world.getBlockAt(x + dx, y + 3, z - 2 + dz).setType(Material.WHITE_WOOL, false);
                    }
                }
                world.getBlockAt(x - 2, y + 1, z - 2).setType(Material.OAK_FENCE, false);
                world.getBlockAt(x - 2, y + 2, z - 2).setType(Material.OAK_FENCE, false);
                world.getBlockAt(x + 2, y + 1, z - 2).setType(Material.OAK_FENCE, false);
                world.getBlockAt(x + 2, y + 2, z - 2).setType(Material.OAK_FENCE, false);
                placeBed(world, x, y + 1, z - 2, Material.WHITE_BED, BlockFace.NORTH);

                world.getBlockAt(x, y + 1, z + 2).setType(Material.CAMPFIRE, false);
                world.getBlockAt(x + 2, y + 1, z + 2).setType(Material.WATER_CAULDRON, false);
                Block crate = world.getBlockAt(x - 2, y + 1, z + 1);
                crate.setType(Material.BARREL, false);
                lootManager.registerContainer(crate, LootChestManager.LootProfile.MEDICAL);
            }
            case 1 -> {
                // Military Checkpoint & Palisade Barricade
                for (int dx = -3; dx <= 3; dx++) {
                    if (Math.abs(dx) == 0) continue; // Gate gap
                    int gy = findGroundBlock(world, x + dx, z, true).getY();
                    world.getBlockAt(x + dx, gy + 1, z).setType(Material.SPRUCE_LOG, false);
                    world.getBlockAt(x + dx, gy + 2, z).setType(Material.SPRUCE_LOG, false);
                    world.getBlockAt(x + dx, gy + 3, z).setType(Material.SPRUCE_FENCE, false);
                }
                world.getBlockAt(x - 2, y + 1, z - 2).setType(Material.IRON_BARS, false);
                world.getBlockAt(x + 2, y + 1, z - 2).setType(Material.IRON_BARS, false);
                world.getBlockAt(x + 3, y + 4, z).setType(Material.RED_WOOL, false);
                world.getBlockAt(x, y + 1, z + 2).setType(Material.CAMPFIRE, false);
                Block armoryChest = world.getBlockAt(x - 2, y + 1, z + 2);
                armoryChest.setType(Material.CHEST, false);
                lootManager.registerContainer(armoryChest, LootChestManager.LootProfile.ARMORY);
                placeRoadsideSignpost(world, x + 2, z + 2,
                        "Військовий Блокпост", "Королівська Варта", "Перевірка На Чуму", "Слава Валленгарду!");
            }
            case 2 -> {
                // Wayside Plague Graveyard & Crypt
                buildPlagueGraveyard(world, x - 3, z - 3, rng);
            }
            default -> {
                // Forester Lumber Camp or Mine Outcrop
                if (rng.nextBoolean()) {
                    buildLumberMillYard(world, x, z, rng);
                } else {
                    buildAbandonedMineEntrance(world, x - 3, z - 3, PALETTES[0], rng);
                }
            }
        }
    }

    private void buildAbandonedMineEntrance(World world, int ox, int oz, Palette pal, SplittableRandom rng) {
        int baseY = computeAverageGroundY(world, ox, oz, 7, 7);
        if (baseY <= world.getSeaLevel()) return;

        // Stone brick & timber portal arch + excavated dark chamber
        for (int dx = 0; dx < 7; dx++) {
            for (int dz = 0; dz < 6; dz++) {
                int x = ox + dx;
                int z = oz + dz;
                int surf = findGroundBlock(world, x, z, true).getY();
                for (int y = Math.min(surf, baseY - 2); y <= baseY; y++) {
                    world.getBlockAt(x, y, z).setType(Material.COBBLESTONE, false);
                }
                boolean archShell = dx == 0 || dx == 6 || dz == 0;
                for (int h = 1; h <= 4; h++) {
                    if (dz <= 3 && (archShell || h == 4)) {
                        Material m = (h == 4) ? Material.MOSSY_STONE_BRICKS
                                : ((dx == 1 || dx == 5) ? Material.DARK_OAK_LOG : Material.STONE_BRICKS);
                        world.getBlockAt(x, baseY + h, z).setType(m, false);
                    } else if (dz <= 3 && (dx == 1 || dx == 5) && h <= 3) {
                        world.getBlockAt(x, baseY + h, z).setType(Material.DARK_OAK_LOG, false);
                    } else {
                        world.getBlockAt(x, baseY + h, z).setType(Material.AIR, false);
                    }
                }
            }
        }
        // Timber crossbeam & iron bars at rear shaft
        for (int dx = 2; dx <= 4; dx++) {
            world.getBlockAt(ox + dx, baseY + 3, oz + 3).setType(Material.DARK_OAK_LOG, false);
            world.getBlockAt(ox + dx, baseY + 1, oz + 1).setType(Material.IRON_BARS, false);
            world.getBlockAt(ox + dx, baseY + 2, oz + 1).setType(Material.IRON_BARS, false);
            world.getBlockAt(ox + dx, baseY, oz + 1).setType(rng.nextBoolean() ? Material.IRON_ORE : Material.COAL_ORE, false);
        }
        // Minecart rails running out of the shaft
        for (int dz = 2; dz <= 6; dz++) {
            int rz = oz + dz;
            int ry = (dz <= 5) ? baseY : findGroundBlock(world, ox + 3, rz, true).getY();
            world.getBlockAt(ox + 3, ry, rz).setType(Material.GRAVEL, false);
            world.getBlockAt(ox + 3, ry + 1, rz).setType(Material.RAIL, false);
        }
        world.getBlockAt(ox + 2, baseY + 3, oz + 2).setType(Material.LANTERN, false);
        world.getBlockAt(ox + 4, baseY + 1, oz + 5).setType(Material.OAK_FENCE, false);
        world.getBlockAt(ox + 4, baseY + 2, oz + 5).setType(Material.LANTERN, false);

        Block armChest = world.getBlockAt(ox + 2, baseY + 1, oz + 2);
        armChest.setType(Material.CHEST, false);
        lootManager.registerContainer(armChest, LootChestManager.LootProfile.ARMORY);
        Block campBarrel = world.getBlockAt(ox + 4, baseY + 1, oz + 2);
        campBarrel.setType(Material.BARREL, false);
        lootManager.registerContainer(campBarrel, LootChestManager.LootProfile.CAMP);
    }

    private void buildLumberMillYard(World world, int ox, int oz, SplittableRandom rng) {
        int baseY = findGroundBlock(world, ox, oz, true).getY();
        if (baseY <= world.getSeaLevel()) return;

        // Stacked timber log piles
        for (int dx = 0; dx < 4; dx++) {
            for (int dz = 0; dz < 2; dz++) {
                int gy = findGroundBlock(world, ox + dx, oz + dz, true).getY();
                world.getBlockAt(ox + dx, gy + 1, oz + dz).setType(Material.SPRUCE_LOG, false);
                if (dx >= 1 && dx <= 2) {
                    world.getBlockAt(ox + dx, gy + 2, oz + dz).setType(Material.SPRUCE_LOG, false);
                }
            }
        }
        // Sawbench with Stonecutter saw blade
        int sy = findGroundBlock(world, ox + 1, oz + 4, true).getY();
        world.getBlockAt(ox, sy + 1, oz + 4).setType(Material.OAK_PLANKS, false);
        world.getBlockAt(ox + 1, sy + 1, oz + 4).setType(Material.STONECUTTER, false);
        world.getBlockAt(ox + 2, sy + 1, oz + 4).setType(Material.OAK_PLANKS, false);
        world.getBlockAt(ox + 4, sy + 1, oz + 3).setType(Material.CAMPFIRE, false);

        Block barrel = world.getBlockAt(ox - 1, sy + 1, oz + 3);
        barrel.setType(Material.BARREL, false);
        lootManager.registerContainer(barrel, LootChestManager.LootProfile.ARMORY);
    }

    private void buildPlagueGraveyard(World world, int ox, int oz, SplittableRandom rng) {
        int baseY = computeAverageGroundY(world, ox, oz, 8, 8);
        if (baseY <= world.getSeaLevel()) return;

        for (int dx = 0; dx <= 7; dx++) {
            for (int dz = 0; dz <= 7; dz++) {
                int x = ox + dx;
                int z = oz + dz;
                int gy = findGroundBlock(world, x, z, true).getY();
                boolean border = dx == 0 || dx == 7 || dz == 0 || dz == 7;
                if (border) {
                    world.getBlockAt(x, gy, z).setType(Material.MOSSY_COBBLESTONE, false);
                    if (dx != 3 || dz != 7) {
                        world.getBlockAt(x, gy + 1, z).setType(
                                (dx + dz) % 2 == 0 ? Material.IRON_BARS : Material.MOSSY_STONE_BRICKS, false);
                    }
                } else {
                    world.getBlockAt(x, gy, z).setType(
                            rng.nextBoolean() ? Material.COARSE_DIRT : Material.PODZOL, false);
                }
            }
        }
        // Headstones (mossy cobblestone + stone bricks)
        int[][] graves = {{2, 2}, {5, 2}, {2, 5}, {5, 5}};
        for (int[] g : graves) {
            int gx = ox + g[0];
            int gz = oz + g[1];
            int gy = findGroundBlock(world, gx, gz, true).getY();
            world.getBlockAt(gx, gy + 1, gz).setType(Material.MOSSY_COBBLESTONE, false);
            world.getBlockAt(gx, gy + 2, gz).setType(Material.STONE_BRICKS, false);
        }
        // Central Crypt Shrine with Church/Medical Loot Chest & Lantern
        int cx = ox + 3;
        int cz = oz + 3;
        int cy = findGroundBlock(world, cx, cz, true).getY();
        world.getBlockAt(cx, cy, cz).setType(Material.MOSSY_STONE_BRICKS, false);
        Block cryptChest = world.getBlockAt(cx, cy + 1, cz);
        cryptChest.setType(Material.CHEST, false);
        lootManager.registerContainer(cryptChest,
                rng.nextBoolean() ? LootChestManager.LootProfile.CHURCH : LootChestManager.LootProfile.MEDICAL);
        world.getBlockAt(cx + 1, cy + 1, cz).setType(Material.MOSSY_STONE_BRICKS, false);
        world.getBlockAt(cx + 1, cy + 2, cz).setType(Material.LANTERN, false);
    }

    private void buildCoachingInnStables(World world, int ox, int oz, Palette pal, SplittableRandom rng) {
        int baseY = computeAverageGroundY(world, ox, oz, 6, 5);
        if (baseY <= world.getSeaLevel()) return;

        for (int dx = 0; dx < 6; dx++) {
            for (int dz = 0; dz < 5; dz++) {
                int x = ox + dx;
                int z = oz + dz;
                world.getBlockAt(x, baseY, z).setType(Material.COARSE_DIRT, false);
                boolean post = (dx == 0 || dx == 5) && (dz == 0 || dz == 4);
                if (post) {
                    for (int h = 1; h <= 3; h++) {
                        world.getBlockAt(x, baseY + h, z).setType(Material.OAK_FENCE, false);
                    }
                } else if (dz == 0 || dx == 0 || dx == 5) {
                    world.getBlockAt(x, baseY + 1, z).setType(Material.OAK_FENCE, false);
                }
                world.getBlockAt(x, baseY + 4, z).setType(pal.roofSlab(), false);
            }
        }
        world.getBlockAt(ox + 1, baseY + 1, oz + 1).setType(Material.HAY_BLOCK, false);
        world.getBlockAt(ox + 2, baseY + 1, oz + 1).setType(Material.HAY_BLOCK, false);
        world.getBlockAt(ox + 4, baseY + 1, oz + 1).setType(Material.WATER_CAULDRON, false);
        world.getBlockAt(ox + 3, baseY + 3, oz + 2).setType(Material.LANTERN, false);
    }

    // ==================== MODULAR MEDIEVAL BUILDING SYNTHESIZER ====================

    private void buildBuilding(World world, int ox, int oz, BuildingRole role, Palette pal, SplittableRandom rng) {
        int w = switch (role) {
            case CITADEL -> 13;
            case WATCHTOWER -> 6;
            default -> 6 + rng.nextInt(5);
        };
        int d = switch (role) {
            case CITADEL -> 11;
            case WATCHTOWER -> 6;
            default -> 6 + rng.nextInt(5);
        };
        int floors = switch (role) {
            case CITADEL, WATCHTOWER -> 3;
            case CHAPEL, TAVERN -> 2;
            default -> 1 + rng.nextInt(2);
        };
        int floorHeight = 4;
        RoofStyle roofStyle = (role == BuildingRole.WATCHTOWER || role == BuildingRole.CITADEL)
                ? RoofStyle.BATTLEMENT : RoofStyle.values()[rng.nextInt(3)];

        int baseY = computeAverageGroundY(world, ox, oz, w, d);
        if (baseY <= world.getSeaLevel() - 1) return;

        int totalH = floors * floorHeight;
        double decay = (role == BuildingRole.CITADEL) ? 0.14 : (0.10 + rng.nextDouble() * 0.24);

        // Foundation plinth + clear interior
        for (int dx = 0; dx < w; dx++) {
            for (int dz = 0; dz < d; dz++) {
                int x = ox + dx;
                int z = oz + dz;
                int surf = findGroundBlock(world, x, z, true).getY();
                for (int y = Math.min(surf, baseY - 4); y < baseY; y++) {
                    Material mat = (rng.nextInt(4) == 0) ? pal.ruinedStone() : pal.baseStone();
                    world.getBlockAt(x, y, z).setType(mat, false);
                }
                for (int y = baseY; y <= baseY + totalH + 5; y++) {
                    world.getBlockAt(x, y, z).setType(Material.AIR, false);
                }
            }
        }

        // Walls & floor plates
        for (int f = 0; f < floors; f++) {
            int fy = baseY + f * floorHeight;
            Material floorMat = (f == 0) ? pal.baseStone() : pal.planks();
            Material wallMat = (f == 0 || role == BuildingRole.CITADEL) ? pal.baseStone() : pal.upperWall();

            for (int dx = 0; dx < w; dx++) {
                for (int dz = 0; dz < d; dz++) {
                    boolean edge = dx == 0 || dx == w - 1 || dz == 0 || dz == d - 1;
                    boolean corner = (dx == 0 || dx == w - 1) && (dz == 0 || dz == d - 1);
                    world.getBlockAt(ox + dx, fy, oz + dz).setType(floorMat, false);
                    if (!edge) continue;

                    for (int h = 1; h < floorHeight; h++) {
                        int wy = fy + h;
                        Material chosen;
                        if (corner) {
                            chosen = pal.timberLog();
                        } else if (h == 2 && (dx % 3 == 2 || dz % 3 == 2)) {
                            int winRoll = rng.nextInt(100);
                            if (winRoll < 26) chosen = Material.AIR;
                            else if (winRoll < 52) chosen = Material.IRON_BARS;
                            else if (winRoll < 74) chosen = Material.OAK_FENCE;
                            else chosen = Material.GLASS_PANE;
                        } else {
                            chosen = (wallMat == pal.baseStone() && rng.nextInt(5) == 0) ? pal.ruinedStone() : wallMat;
                        }
                        world.getBlockAt(ox + dx, wy, oz + dz).setType(chosen, false);
                    }
                    world.getBlockAt(ox + dx, fy + floorHeight, oz + dz).setType(pal.timberLog(), false);
                }
            }
        }

        // Optional annex wing for non-tower/citadel structures
        if (role != BuildingRole.WATCHTOWER && role != BuildingRole.CITADEL && rng.nextInt(100) < 42) {
            buildAnnexWing(world, ox + w - 1, baseY, oz + 1, 3 + rng.nextInt(2), 4, pal, rng);
        }

        buildRoof(world, ox, baseY + totalH, oz, w, d, roofStyle, pal, role, rng);

        // Main doorway
        int doorX = ox + w / 2;
        int doorZ = oz + d - 1;
        Block doorLower = world.getBlockAt(doorX, baseY + 1, doorZ);
        Block doorUpper = world.getBlockAt(doorX, baseY + 2, doorZ);
        doorLower.setType(pal.doorMat(), false);
        doorUpper.setType(pal.doorMat(), false);
        if (doorLower.getBlockData() instanceof Door dLow && doorUpper.getBlockData() instanceof Door dUp) {
            dLow.setFacing(BlockFace.SOUTH);
            dUp.setFacing(BlockFace.SOUTH);
            dLow.setHalf(Bisected.Half.BOTTOM);
            dUp.setHalf(Bisected.Half.TOP);
            doorLower.setBlockData(dLow, false);
            doorUpper.setBlockData(dUp, false);
        }
        if (rng.nextInt(100) < 22) {
            barricadeManager.addPlankBarricade(doorLower, null);
        }

        if (floors > 1) {
            int lx = ox + 1;
            int lz = oz + 1;
            int topY = (roofStyle == RoofStyle.BATTLEMENT) ? baseY + totalH : baseY + totalH - 1;
            for (int y = baseY + 1; y <= topY; y++) {
                Block ladder = world.getBlockAt(lx, y, lz);
                ladder.setType(Material.LADDER, false);
                if (ladder.getBlockData() instanceof Directional dir) {
                    dir.setFacing(BlockFace.SOUTH);
                    ladder.setBlockData(dir, false);
                }
            }
        }

        furnishBuilding(world, ox, baseY, oz, w, d, role, pal, rng);
        applyRuinationPass(world, ox, baseY, oz, w, d, totalH, decay, pal, rng);
    }

    private void buildAnnexWing(World world, int ax, int baseY, int az, int aw, int ad, Palette pal, SplittableRandom rng) {
        for (int dx = 0; dx < aw; dx++) {
            for (int dz = 0; dz < ad; dz++) {
                boolean edge = dx == aw - 1 || dz == 0 || dz == ad - 1;
                world.getBlockAt(ax + dx, baseY, az + dz).setType(pal.baseStone(), false);
                for (int h = 1; h <= 3; h++) {
                    Material m = edge ? (h == 1 ? pal.baseStone() : pal.upperWall()) : Material.AIR;
                    world.getBlockAt(ax + dx, baseY + h, az + dz).setType(m, false);
                }
                world.getBlockAt(ax + dx, baseY + 4, az + dz).setType(rng.nextInt(4) == 0 ? Material.AIR : pal.roofSlab(), false);
            }
        }
        world.getBlockAt(ax, baseY + 1, az + ad / 2).setType(Material.AIR, false);
        world.getBlockAt(ax, baseY + 2, az + ad / 2).setType(Material.AIR, false);
    }

    private void buildRoof(World world, int ox, int ry, int oz, int w, int d, RoofStyle style,
                           Palette pal, BuildingRole role, SplittableRandom rng) {
        if (style == RoofStyle.BATTLEMENT) {
            for (int dx = 0; dx < w; dx++) {
                for (int dz = 0; dz < d; dz++) {
                    world.getBlockAt(ox + dx, ry, oz + dz).setType(pal.planks(), false);
                    boolean edge = dx == 0 || dx == w - 1 || dz == 0 || dz == d - 1;
                    if (edge && (dx + dz) % 2 == 0) {
                        world.getBlockAt(ox + dx, ry + 1, oz + dz).setType(pal.baseStone(), false);
                    }
                }
            }
            if (role == BuildingRole.CITADEL) {
                for (int h = 1; h <= 4; h++) {
                    world.getBlockAt(ox + w / 2, ry + h, oz + d / 2).setType(h == 1 ? Material.OAK_FENCE : pal.bannerWool(), false);
                }
            }
            return;
        }

        if (style == RoofStyle.GABLE_X) {
            int halfW = (w + 1) / 2;
            for (int h = 0; h < halfW; h++) {
                for (int dz = -1; dz <= d; dz++) {
                    int lx = ox + h;
                    int rx = ox + w - 1 - h;
                    setStair(world.getBlockAt(lx, ry + h, oz + dz), pal.roofStairs(), BlockFace.EAST);
                    setStair(world.getBlockAt(rx, ry + h, oz + dz), pal.roofStairs(), BlockFace.WEST);
                    if (lx == rx) world.getBlockAt(lx, ry + h, oz + dz).setType(pal.roofSlab(), false);
                }
            }
        } else {
            int halfD = (d + 1) / 2;
            for (int h = 0; h < halfD; h++) {
                for (int dx = -1; dx <= w; dx++) {
                    int nz = oz + h;
                    int sz = oz + d - 1 - h;
                    setStair(world.getBlockAt(ox + dx, ry + h, nz), pal.roofStairs(), BlockFace.SOUTH);
                    setStair(world.getBlockAt(ox + dx, ry + h, sz), pal.roofStairs(), BlockFace.NORTH);
                }
            }
        }

        if (role == BuildingRole.CHAPEL) {
            int bx = ox + w / 2;
            int bz = oz + d / 2;
            for (int y = ry; y <= ry + 4; y++) {
                world.getBlockAt(bx, y, bz).setType(y == ry + 4 ? pal.roofSlab() : pal.timberLog(), false);
            }
            world.getBlockAt(bx, ry + 3, bz + 1).setType(Material.BELL, false);
        } else if (rng.nextInt(100) < 55) {
            int chX = ox + 1;
            int chZ = oz + 1;
            for (int y = ry; y <= ry + 3; y++) {
                world.getBlockAt(chX, y, chZ).setType(Material.COBBLESTONE, false);
            }
        }
    }

    private void furnishBuilding(World world, int ox, int baseY, int oz, int w, int d,
                                 BuildingRole role, Palette pal, SplittableRandom rng) {
        Block lootBlock = world.getBlockAt(ox + w - 2, baseY + 1, oz + 1);
        lootBlock.setType(rng.nextBoolean() ? Material.CHEST : Material.BARREL, false);
        lootManager.registerContainer(lootBlock, role.lootProfile);

        switch (role) {
            case CITADEL -> {
                // Royal throne, red/colored carpet aisle & extra lord archive chest on 2nd floor
                for (int dz = 2; dz < d - 2; dz++) {
                    world.getBlockAt(ox + w / 2, baseY + 1, oz + dz).setType(pal.carpetMat(), false);
                }
                world.getBlockAt(ox + w / 2, baseY + 1, oz + 1).setType(pal.bannerWool(), false);
                world.getBlockAt(ox + w / 2, baseY + 2, oz + 1).setType(Material.GOLD_BLOCK, false);
                Block armChest = world.getBlockAt(ox + 2, baseY + 1, oz + 1);
                armChest.setType(Material.CHEST, false);
                lootManager.registerContainer(armChest, LootChestManager.LootProfile.ARMORY);

                Block upChest = world.getBlockAt(ox + w - 2, baseY + 5, oz + 1);
                upChest.setType(Material.BARREL, false);
                lootManager.registerContainer(upChest, LootChestManager.LootProfile.TAVERN);
                placeBed(world, ox + 2, baseY + 5, oz + d - 2, Material.RED_BED, BlockFace.NORTH);
            }
            case HOSPITAL -> {
                placeBed(world, ox + 2, baseY + 1, oz + d - 3, Material.WHITE_BED, BlockFace.NORTH);
                placeBed(world, ox + w - 3, baseY + 1, oz + d - 3, Material.WHITE_BED, BlockFace.NORTH);
                world.getBlockAt(ox + 1, baseY + 1, oz + 2).setType(Material.CAULDRON, false);
            }
            case FORGE -> {
                world.getBlockAt(ox + 2, baseY + 1, oz + 1).setType(Material.FURNACE, false);
                world.getBlockAt(ox + 3, baseY + 1, oz + 1).setType(Material.ANVIL, false);
                Block extra = world.getBlockAt(ox + 4, baseY + 1, oz + 1);
                if (extra.getX() < ox + w - 1) {
                    extra.setType(Material.BARREL, false);
                    lootManager.registerContainer(extra, LootChestManager.LootProfile.ARMORY);
                }
            }
            case TAVERN -> {
                world.getBlockAt(ox + 2, baseY + 1, oz + 2).setType(Material.OAK_FENCE, false);
                world.getBlockAt(ox + 2, baseY + 2, oz + 2).setType(Material.OAK_PRESSURE_PLATE, false);
                Block keg = world.getBlockAt(ox + 1, baseY + 1, oz + d - 2);
                keg.setType(Material.BARREL, false);
                lootManager.registerContainer(keg, LootChestManager.LootProfile.TAVERN);
            }
            case CHAPEL -> {
                world.getBlockAt(ox + w / 2, baseY + 1, oz + 1).setType(Material.LECTERN, false);
                world.getBlockAt(ox + 2, baseY + 1, oz + 3).setType(Material.OAK_STAIRS, false);
            }
            default -> {
                world.getBlockAt(ox + 2, baseY + 1, oz + 2).setType(Material.CRAFTING_TABLE, false);
                placeBed(world, ox + 1, baseY + 1, oz + d - 2, Material.RED_BED, BlockFace.NORTH);
            }
        }
    }

    private void applyRuinationPass(World world, int ox, int baseY, int oz, int w, int d, int totalH,
                                    double decay, Palette pal, SplittableRandom rng) {
        for (int dx = 0; dx < w; dx++) {
            for (int dz = 0; dz < d; dz++) {
                if (dx > 0 && dx < w - 1 && dz > 0 && dz < d - 1 && rng.nextDouble() < decay * 0.25) {
                    Block ceilingSpot = world.getBlockAt(ox + dx, baseY + totalH - 1, oz + dz);
                    if (ceilingSpot.getType().isAir()) ceilingSpot.setType(Material.COBWEB, false);
                }
                for (int ry = baseY + totalH; ry <= baseY + totalH + 5; ry++) {
                    Block rb = world.getBlockAt(ox + dx, ry, oz + dz);
                    if (!rb.getType().isAir() && rng.nextDouble() < decay * 0.45) {
                        rb.setType(Material.AIR, false);
                    }
                }
                boolean outer = dx == 0 || dx == w - 1 || dz == 0 || dz == d - 1;
                if (outer && rng.nextDouble() < decay * 0.35) {
                    int vy = baseY + 2 + rng.nextInt(Math.max(1, totalH - 1));
                    Block vb = world.getBlockAt(ox + dx, vy, oz + dz);
                    if (vb.getType() == pal.baseStone() || vb.getType() == pal.upperWall()) {
                        vb.setType(pal.ruinedStone(), false);
                    }
                }
            }
        }
    }

    // ==================== ROLLING TERRAIN-AWARE A* PATHFINDER & ROAD BUILDER ====================

    private void enqueueNextRoadStep(World world, RoadTracerState st) {
        double distToGoal = Math.hypot(st.goalX - st.curX, st.goalZ - st.curZ);
        if (distToGoal <= 16.0 || st.steps >= 95 || st.stalledCount >= 5) {
            if (distToGoal <= 16.0) {
                db.insertPoi(new DatabaseManager.PoiRecord(st.roadKey, "ROAD", world.getName(), st.goalX,
                        findGroundBlock(world, st.goalX, st.goalZ, true).getY(), st.goalZ, 16));
                completedPois.add(st.roadKey);
            }
            return;
        }

        double dirX = (st.goalX - st.curX) / Math.max(1.0, distToGoal);
        double dirZ = (st.goalZ - st.curZ) / Math.max(1.0, distToGoal);
        int lookAhead = (int) Math.min(24.0, distToGoal);
        int centerX = st.curX + (int) Math.round(dirX * lookAhead);
        int centerZ = st.curZ + (int) Math.round(dirZ * lookAhead);

        enqueueTask(st.roadKey + "_s" + st.steps, "ROAD_SEG", centerX, centerZ, 3, false, true, () -> {
            st.steps++;
            int targetX = distToGoal <= 36.0 ? st.goalX : centerX;
            int targetZ = distToGoal <= 36.0 ? st.goalZ : centerZ;

            List<int[]> path = findLocalTerrainPath(world, st.curX, st.curZ, targetX, targetZ, st.rng);
            if (path.size() < 2) {
                st.stalledCount++;
                enqueueNextRoadStep(world, st);
                return;
            }

            int result = layPathWithBridgeAndRockRules(world, path, st.rng);
            int nextIdx = result >= 0 ? result : path.size() - 1;
            int[] last = path.get(Math.min(path.size() - 1, Math.max(0, nextIdx)));
            st.curX = last[0];
            st.curZ = last[1];

            double newDist = Math.hypot(st.goalX - st.curX, st.goalZ - st.curZ);
            if (newDist < st.bestDist - 8.0) {
                st.bestDist = newDist;
                st.stalledCount = 0;
            } else {
                st.stalledCount++;
            }

            if (result == -2) {
                db.insertPoi(new DatabaseManager.PoiRecord(st.roadKey, "ROAD_PIER", world.getName(), st.curX,
                        findGroundBlock(world, st.curX, st.curZ, true).getY(), st.curZ, 16));
                completedPois.add(st.roadKey);
                return;
            }

            enqueueNextRoadStep(world, st);
        });
    }

    private record Node(int x, int z, double g, double f) {}

    private List<int[]> findLocalTerrainPath(World world, int startX, int startZ, int targetX, int targetZ, SplittableRandom rng) {
        final int step = 2;
        int sx = Math.round(startX / (float) step) * step;
        int sz = Math.round(startZ / (float) step) * step;
        int tx = Math.round(targetX / (float) step) * step;
        int tz = Math.round(targetZ / (float) step) * step;

        int midX = (sx + tx) / 2;
        int midZ = (sz + tz) / 2;
        int bound = 42; // Well within preloaded chunkRadius=3 (48..63 blocks)

        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::f));
        Map<Long, Double> gScore = new HashMap<>();
        Map<Long, Long> cameFrom = new HashMap<>();
        Set<Long> closed = new HashSet<>();

        long startKey = packKey(sx, sz);
        gScore.put(startKey, 0.0);
        open.add(new Node(sx, sz, 0.0, Math.hypot(tx - sx, tz - sz)));

        int[] bestSoFar = {sx, sz};
        double bestGoalDist = Math.hypot(tx - sx, tz - sz);
        int iter = 0;

        int[][] dirs = {{step, 0}, {-step, 0}, {0, step}, {0, -step}, {step, step}, {-step, -step}, {step, -step}, {-step, step}};
        while (!open.isEmpty() && iter < 650) {
            iter++;
            Node cur = open.poll();
            long cKey = packKey(cur.x(), cur.z());
            if (!closed.add(cKey)) continue;

            double dGoal = Math.hypot(tx - cur.x(), tz - cur.z());
            if (dGoal < bestGoalDist) {
                bestGoalDist = dGoal;
                bestSoFar[0] = cur.x();
                bestSoFar[1] = cur.z();
            }
            if (dGoal <= 4.0) {
                bestSoFar[0] = cur.x();
                bestSoFar[1] = cur.z();
                break;
            }

            Block curGround = findGroundBlock(world, cur.x(), cur.z(), true);
            int curY = curGround.getY();

            for (int[] d : dirs) {
                int nx = cur.x() + d[0];
                int nz = cur.z() + d[1];
                if (Math.abs(nx - midX) > bound || Math.abs(nz - midZ) > bound) continue;
                long nKey = packKey(nx, nz);
                if (closed.contains(nKey)) continue;

                Block nb = findGroundBlock(world, nx, nz, true);
                double moveCost = Math.hypot(d[0], d[1]);
                double penalty = 0.0;

                if (nb.isLiquid()) {
                    int depth = countWaterDepth(world, nx, nz);
                    penalty += 140.0 + depth * 45.0; // Steer strongly around water/bays
                } else {
                    int dy = Math.abs(nb.getY() - curY);
                    if (dy >= 3) penalty += 520.0; // Avoid cliff walls
                    else if (dy == 2) penalty += 38.0;
                    else penalty += dy * 6.0;

                    if (NATURAL_ROCKS.contains(nb.getType())) {
                        penalty += 300.0; // Avoid Terra boulders & rock peaks!
                    }
                    // Subtle organic curve noise so open plains trails wander slightly
                    double wave = Math.abs(Math.sin((nx * 0.031) + (nz * 0.027))) * 1.4;
                    penalty += wave;
                }

                double tentativeG = cur.g() + moveCost + penalty;
                if (tentativeG < gScore.getOrDefault(nKey, Double.MAX_VALUE)) {
                    gScore.put(nKey, tentativeG);
                    cameFrom.put(nKey, cKey);
                    open.add(new Node(nx, nz, tentativeG, tentativeG + Math.hypot(tx - nx, tz - nz) * 1.15));
                }
            }
        }

        List<int[]> result = new ArrayList<>();
        long curr = packKey(bestSoFar[0], bestSoFar[1]);
        while (cameFrom.containsKey(curr)) {
            result.add(new int[]{unpackX(curr), unpackZ(curr)});
            curr = cameFrom.get(curr);
        }
        result.add(new int[]{sx, sz});
        Collections.reverse(result);
        return result;
    }

    /**
     * Lays continuous terrain trails and narrow-creek arched wooden bridges.
     *
     * @return -2 if terminated at an ocean/bay shore pier, -1 if whole path completed cleanly,
     *         or a bank index if paused right before a creek crossing for the next step
     */
    private int layPathWithBridgeAndRockRules(World world, List<int[]> nodes, SplittableRandom rng) {
        List<int[]> dense = new ArrayList<>();
        for (int i = 0; i < nodes.size() - 1; i++) {
            int[] a = nodes.get(i);
            int[] b = nodes.get(i + 1);
            double dist = Math.hypot(b[0] - a[0], b[1] - a[1]);
            int subs = Math.max(1, (int) Math.ceil(dist / 0.8));
            for (int s = 0; s < subs; s++) {
                double t = (double) s / subs;
                int px = (int) Math.round(a[0] + (b[0] - a[0]) * t);
                int pz = (int) Math.round(a[1] + (b[1] - a[1]) * t);
                if (dense.isEmpty() || dense.get(dense.size() - 1)[0] != px || dense.get(dense.size() - 1)[1] != pz) {
                    dense.add(new int[]{px, pz});
                }
            }
        }

        int i = 0;
        while (i < dense.size()) {
            int[] pt = dense.get(i);
            Block surf = findGroundBlock(world, pt[0], pt[1], true);

            if (surf.isLiquid()) {
                int j = i;
                while (j < dense.size() && findGroundBlock(world, dense.get(j)[0], dense.get(j)[1], true).isLiquid()) {
                    j++;
                }
                int waterSpan = j - i;
                if (j >= dense.size()) {
                    int aheadWater = checkAheadWaterSpan(world, dense, i);
                    if (aheadWater <= 14 && i > 0) {
                        return Math.max(0, (i * Math.max(1, nodes.size() - 1)) / Math.max(1, dense.size()) - 1);
                    }
                    if (i > 0) {
                        int[] prev = dense.get(i - 1);
                        int[] next = dense.get(Math.min(dense.size() - 1, i + 1));
                        buildCoastalPier(world, prev[0], prev[1], next[0], next[1]);
                    }
                    return -2;
                }
                if (waterSpan > 14) {
                    if (i > 0) {
                        int[] prev = dense.get(i - 1);
                        int[] next = dense.get(Math.min(dense.size() - 1, i + 1));
                        buildCoastalPier(world, prev[0], prev[1], next[0], next[1]);
                    }
                    return -2;
                }
                buildSolidWoodenBridge(world, dense, i, j);
                i = j;
                continue;
            }

            stampNaturalRoadSlice(world, pt[0], pt[1], rng);
            i++;
        }
        return -1;
    }

    private int checkAheadWaterSpan(World world, List<int[]> dense, int startIdx) {
        int[] a = dense.get(Math.max(0, startIdx - 1));
        int[] b = dense.get(Math.min(dense.size() - 1, startIdx + 1));
        double dx = b[0] - a[0];
        double dz = b[1] - a[1];
        double len = Math.max(1.0, Math.hypot(dx, dz));
        double ux = dx / len;
        double uz = dz / len;
        int span = 0;
        for (int s = 0; s <= 18; s++) {
            int x = (int) Math.round(dense.get(startIdx)[0] + ux * s);
            int z = (int) Math.round(dense.get(startIdx)[1] + uz * s);
            if (findGroundBlock(world, x, z, true).isLiquid()) span++;
            else if (span > 0) break;
        }
        return span;
    }

    private void stampNaturalRoadSlice(World world, int cx, int cz, SplittableRandom rng) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                double r = Math.hypot(dx, dz);
                if (r > 1.25 && rng.nextInt(100) < 55) continue;

                int bx = cx + dx;
                int bz = cz + dz;
                Block surf = findGroundBlock(world, bx, bz, true);
                if (surf.isLiquid()) continue;

                Material m = surf.getType();
                if (BUILT_STRUCT_MATS.contains(m)) continue;

                // Never turn stone boulders or sheer cliffs into dirt/path!
                if (NATURAL_ROCKS.contains(m) || maxNeighborSlope(world, bx, surf.getY(), bz) >= 3) {
                    continue;
                }

                // Clear low foliage / wild center obstacles safely
                clearFoliageAbove(world, bx, surf.getY(), bz, r <= 0.6);

                if (m == Material.SAND || m == Material.RED_SAND) {
                    // Reinforce sand bed so beach tracks never leave empty holes
                    Block below = surf.getRelative(BlockFace.DOWN);
                    if (!below.getType().isSolid() || below.getType() == Material.SAND) {
                        below.setType(Material.SANDSTONE, false);
                    }
                    surf.setType(rng.nextInt(3) == 0 ? Material.GRAVEL : Material.COARSE_DIRT, false);
                    continue;
                }

                // Dirt path ONLY on perfectly flat inner center (no pixel-step gaps on slopes!)
                boolean isFlat = maxNeighborSlope(world, bx, surf.getY(), bz) == 0;
                Material chosen;
                if (r <= 0.6 && isFlat && rng.nextInt(100) < 55) {
                    chosen = Material.DIRT_PATH;
                } else {
                    chosen = switch (rng.nextInt(5)) {
                        case 0, 1 -> Material.COARSE_DIRT;
                        case 2 -> Material.GRAVEL;
                        case 3 -> Material.MOSSY_COBBLESTONE;
                        default -> Material.ROOTED_DIRT;
                    };
                }
                surf.setType(chosen, false);
            }
        }
    }

    private void buildSolidWoodenBridge(World world, List<int[]> dense, int startIdx, int endIdx) {
        int[] firstWater = dense.get(startIdx);
        int[] lastWater = dense.get(Math.min(dense.size() - 1, endIdx - 1));
        int waterSurfaceY = Math.max(world.getSeaLevel(), findGroundBlock(world, firstWater[0], firstWater[1], true).getY());
        int span = Math.max(1, endIdx - startIdx);

        double vx = lastWater[0] - firstWater[0];
        double vz = lastWater[1] - firstWater[1];
        double len = Math.max(1.0, Math.hypot(vx, vz));
        // Perpendicular unit vector for 3-wide bridge deck + railings
        double px = -vz / len;
        double pz = vx / len;

        for (int k = Math.max(0, startIdx - 1); k <= Math.min(dense.size() - 1, endIdx); k++) {
            int[] pt = dense.get(k);
            double progress = (double) (k - startIdx) / span;
            int arch = (progress > 0.25 && progress < 0.75 && span >= 5) ? 1 : 0;
            int deckY = waterSurfaceY + 1 + arch;

            for (int w = -1; w <= 1; w++) {
                int bx = (int) Math.round(pt[0] + px * w);
                int bz = (int) Math.round(pt[1] + pz * w);
                Block deck = world.getBlockAt(bx, deckY, bz);
                deck.setType(Material.OAK_PLANKS, false);
                for (int clear = 1; clear <= 3; clear++) {
                    world.getBlockAt(bx, deckY + clear, bz).setType(Material.AIR, false);
                }
            }

            // Solid side fence rails + occasional oak pilings down to river bed
            int lx = (int) Math.round(pt[0] + px * 1.4);
            int lz = (int) Math.round(pt[1] + pz * 1.4);
            int rx = (int) Math.round(pt[0] - px * 1.4);
            int rz = (int) Math.round(pt[1] - pz * 1.4);
            world.getBlockAt(lx, deckY, lz).setType(Material.SPRUCE_PLANKS, false);
            world.getBlockAt(rx, deckY, rz).setType(Material.SPRUCE_PLANKS, false);
            world.getBlockAt(lx, deckY + 1, lz).setType(Material.OAK_FENCE, false);
            world.getBlockAt(rx, deckY + 1, rz).setType(Material.OAK_FENCE, false);

            if ((k - startIdx) % 4 == 0) {
                sinkBridgePiling(world, lx, deckY - 1, lz);
                sinkBridgePiling(world, rx, deckY - 1, rz);
            }
        }
    }

    private void buildCoastalPier(World world, int shoreX, int shoreZ, int waterX, int waterZ) {
        double dx = waterX - shoreX;
        double dz = waterZ - shoreZ;
        double len = Math.max(1.0, Math.hypot(dx, dz));
        double ux = dx / len;
        double uz = dz / len;
        double px = -uz;
        double pz = ux;
        int deckY = world.getSeaLevel() + 1;

        for (int step = 0; step <= 5; step++) {
            int cx = (int) Math.round(shoreX + ux * step);
            int cz = (int) Math.round(shoreZ + uz * step);
            for (int w = -1; w <= 1; w++) {
                int bx = (int) Math.round(cx + px * w);
                int bz = (int) Math.round(cz + pz * w);
                world.getBlockAt(bx, deckY, bz).setType(Material.OAK_PLANKS, false);
                world.getBlockAt(bx, deckY + 1, bz).setType(Material.AIR, false);
                world.getBlockAt(bx, deckY + 2, bz).setType(Material.AIR, false);
            }
            if (step == 0 || step == 5) {
                sinkBridgePiling(world, (int) Math.round(cx + px), deckY - 1, (int) Math.round(cz + pz));
                sinkBridgePiling(world, (int) Math.round(cx - px), deckY - 1, (int) Math.round(cz - pz));
            }
        }
        int endX = (int) Math.round(shoreX + ux * 5);
        int endZ = (int) Math.round(shoreZ + uz * 5);
        world.getBlockAt(endX + (int) Math.round(px), deckY + 1, endZ + (int) Math.round(pz)).setType(Material.OAK_FENCE, false);
        world.getBlockAt(endX + (int) Math.round(px), deckY + 2, endZ + (int) Math.round(pz)).setType(Material.LANTERN, false);
        Block crate = world.getBlockAt(endX - (int) Math.round(px), deckY + 1, endZ - (int) Math.round(pz));
        crate.setType(Material.BARREL, false);
        lootManager.registerContainer(crate, LootChestManager.LootProfile.CAMP);
        logger.info("[WorldGen] Дорога зупинилась біля великої води — зведено пристань біля X:" + endX + " Z:" + endZ);
    }

    private void sinkBridgePiling(World world, int x, int startY, int z) {
        for (int y = startY; y >= world.getMinHeight() + 1 && y >= startY - 12; y--) {
            Block b = world.getBlockAt(x, y, z);
            if (b.getType().isSolid() && !b.isLiquid() && !Tag.LEAVES.isTagged(b.getType())) break;
            b.setType(Material.OAK_LOG, false);
        }
    }

    // ==================== TERRAIN PROBING HELPERS ====================

    private Block findGroundBlock(World world, int x, int z, boolean skipCanopyLogs) {
        int y = Math.min(world.getMaxHeight() - 2, world.getHighestBlockYAt(x, z));
        while (y > world.getMinHeight() + 1) {
            Block b = world.getBlockAt(x, y, z);
            if (b.isLiquid()) return b;
            Material m = b.getType();
            if (isFoliageOrCanopy(m, skipCanopyLogs)) {
                y--;
                continue;
            }
            return b;
        }
        return world.getBlockAt(x, world.getSeaLevel(), z);
    }

    private boolean isFoliageOrCanopy(Material m, boolean skipLogs) {
        if (m.isAir() || !m.isSolid()) return true;
        if (Tag.LEAVES.isTagged(m) || m == Material.BAMBOO || m == Material.CACTUS
                || m == Material.AZALEA || m == Material.FLOWERING_AZALEA || m == Material.MOSS_CARPET) {
            return true;
        }
        return skipLogs && Tag.LOGS.isTagged(m);
    }

    private void clearFoliageAbove(World world, int x, int groundY, int z, boolean clearCenterLog) {
        for (int dy = 1; dy <= 3; dy++) {
            Block b = world.getBlockAt(x, groundY + dy, z);
            Material m = b.getType();
            if (m.isAir() || b.isLiquid() || BUILT_STRUCT_MATS.contains(m)) continue;
            if (!m.isSolid() || Tag.LEAVES.isTagged(m) || m == Material.BAMBOO || m == Material.CACTUS
                    || (clearCenterLog && Tag.LOGS.isTagged(m))) {
                b.setType(Material.AIR, false);
            }
        }
    }

    private int maxNeighborSlope(World world, int x, int y, int z) {
        int maxDiff = 0;
        int[][] off = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] o : off) {
            Block nb = findGroundBlock(world, x + o[0], z + o[1], true);
            maxDiff = Math.max(maxDiff, Math.abs(nb.getY() - y));
        }
        return maxDiff;
    }

    private int countWaterDepth(World world, int x, int z) {
        int y = findGroundBlock(world, x, z, true).getY();
        int depth = 0;
        while (depth < 8 && y - depth > world.getMinHeight() + 1 && world.getBlockAt(x, y - depth, z).isLiquid()) {
            depth++;
        }
        return depth;
    }

    private int[] findDryFlatSpot(World world, int cx, int cz, int searchRadius, int checkSpan) {
        int bestX = cx;
        int bestZ = cz;
        int bestSlope = Integer.MAX_VALUE;
        for (int dx = -searchRadius; dx <= searchRadius; dx += 6) {
            for (int dz = -searchRadius; dz <= searchRadius; dz += 6) {
                int x = cx + dx;
                int z = cz + dz;
                Block b = findGroundBlock(world, x, z, true);
                if (b.isLiquid() || b.getY() <= world.getSeaLevel()) continue;
                int yMin = b.getY(), yMax = b.getY();
                int[] offsets = {0, checkSpan};
                for (int ox : offsets) {
                    for (int oz : offsets) {
                        Block corner = findGroundBlock(world, x + ox, z + oz, true);
                        if (corner.isLiquid()) {
                            yMax += 99;
                        } else {
                            yMin = Math.min(yMin, corner.getY());
                            yMax = Math.max(yMax, corner.getY());
                        }
                    }
                }
                int slope = yMax - yMin;
                if (slope < bestSlope) {
                    bestSlope = slope;
                    bestX = x;
                    bestZ = z;
                }
            }
        }
        return bestSlope <= 16 ? new int[]{bestX, bestZ} : null;
    }

    private int computeAverageGroundY(World world, int ox, int oz, int w, int d) {
        int sum = 0;
        int n = 0;
        for (int dx = 0; dx < w; dx += 2) {
            for (int dz = 0; dz < d; dz += 2) {
                sum += findGroundBlock(world, ox + dx, oz + dz, true).getY();
                n++;
            }
        }
        return n > 0 ? (sum / n) : findGroundBlock(world, ox, oz, true).getY();
    }

    private void setStair(Block block, Material mat, BlockFace facing) {
        block.setType(mat, false);
        BlockData bd = block.getBlockData();
        if (bd instanceof Stairs st) {
            st.setFacing(facing);
            block.setBlockData(st, false);
        }
    }

    public static void placeBed(World world, int footX, int y, int footZ, Material bedMat, BlockFace facing) {
        Block foot = world.getBlockAt(footX, y, footZ);
        Block head = foot.getRelative(facing);
        foot.setType(bedMat, false);
        head.setType(bedMat, false);
        if (foot.getBlockData() instanceof Bed fBed && head.getBlockData() instanceof Bed hBed) {
            fBed.setPart(Bed.Part.FOOT);
            fBed.setFacing(facing);
            hBed.setPart(Bed.Part.HEAD);
            hBed.setFacing(facing);
            foot.setBlockData(fBed, false);
            head.setBlockData(hBed, false);
        }
    }

    private static long packKey(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static int unpackX(long k) {
        return (int) (k >> 32);
    }

    private static int unpackZ(long k) {
        return (int) k;
    }
}
