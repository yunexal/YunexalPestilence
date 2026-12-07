package com.yunexal.zomboid.blocks;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.squad.SquadManager;
import com.yunexal.zomboid.state.StateManager;
import com.yunexal.zomboid.storage.DatabaseManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Door;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class BarricadeManager implements Listener {

    public static final class BarricadeState {
        public final String blockKey;
        public final String world;
        public final int x, y, z;
        public int planks;
        public int hp;
        public UUID ownerUuid;
        public long lastZombieBashAt = 0L;

        public BarricadeState(String blockKey, String world, int x, int y, int z, int planks, int hp, UUID ownerUuid) {
            this.blockKey = blockKey;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.planks = planks;
            this.hp = hp;
            this.ownerUuid = ownerUuid;
        }
    }

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final DatabaseManager db;
    private final NoiseBus noiseBus;
    private final StateManager stateManager;
    private final NamespacedKey displayKey;
    private final Map<String, BarricadeState> barricades = new ConcurrentHashMap<>();
    private SquadManager squadManager;

    public BarricadeManager(Plugin plugin, ZomboidConfig cfg, DatabaseManager db, NoiseBus noiseBus, StateManager stateManager) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.db = db;
        this.noiseBus = noiseBus;
        this.stateManager = stateManager;
        this.displayKey = new NamespacedKey(plugin, "barricade_block_key");
    }

    public void setSquadManager(SquadManager squadManager) {
        this.squadManager = squadManager;
    }

    public void loadFromDb() {
        barricades.clear();
        for (DatabaseManager.BarricadeRecord rec : db.loadAllBarricades()) {
            BarricadeState st = new BarricadeState(
                    rec.blockKey(), rec.world(), rec.x(), rec.y(), rec.z(), rec.planks(), rec.hp(), rec.ownerUuid()
            );
            barricades.put(rec.blockKey(), st);
            World w = Bukkit.getWorld(rec.world());
            if (w != null && w.isChunkLoaded(rec.x() >> 4, rec.z() >> 4)) {
                syncDisplays(st);
            }
        }
    }

    public static String keyOf(Block block) {
        Block base = normalizeDoorBase(block);
        return base.getWorld().getName() + ":" + base.getX() + ":" + base.getY() + ":" + base.getZ();
    }

    public static Block normalizeDoorBase(Block b) {
        if (b.getBlockData() instanceof Door door && door.getHalf() == Bisected.Half.TOP) {
            return b.getRelative(BlockFace.DOWN);
        }
        return b;
    }

    public boolean isBarricaded(Block block) {
        BarricadeState st = barricades.get(keyOf(block));
        return st != null && st.planks > 0 && st.hp > 0;
    }

    public boolean addPlankBarricade(Block target, UUID ownerUuid) {
        Block base = normalizeDoorBase(target);
        String key = keyOf(base);
        BarricadeState st = barricades.get(key);
        if (st == null) {
            st = new BarricadeState(key, base.getWorld().getName(), base.getX(), base.getY(), base.getZ(),
                    1, cfg.barricadeHpPerPlank, ownerUuid);
            barricades.put(key, st);
        } else if (st.planks >= cfg.barricadeMaxPlanks) {
            return false;
        } else {
            st.planks++;
            st.hp = Math.min(cfg.barricadeMaxPlanks * cfg.barricadeHpPerPlank, st.planks * cfg.barricadeHpPerPlank);
        }

        // Force close door if open
        if (base.getBlockData() instanceof Door door && door.isOpen()) {
            door.setOpen(false);
            base.setBlockData(door);
        }
        persistAndSync(st);
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDoorInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Block clicked = event.getClickedBlock();
        if (clicked == null) return;

        boolean isDoor = clicked.getType().name().endsWith("_DOOR") || clicked.getType().name().endsWith("_TRAPDOOR");
        boolean isGlass = clicked.getType().name().contains("GLASS");
        ItemStack hand = event.getItem();
        Player player = event.getPlayer();

        String key = keyOf(clicked);
        BarricadeState existing = barricades.get(key);

        // Left-clicking a barricaded door/window -> raid / break plank
        if (event.getAction() == Action.LEFT_CLICK_BLOCK && existing != null && existing.planks > 0) {
            if (player.hasPermission("zomboid.admin") && player.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
            boolean tool = isAxeOrCrowbar(hand);
            int dmg = tool ? cfg.barricadePlayerAxeDamage : cfg.barricadePlayerHandDamage;
            damageBarricade(existing, dmg, clicked.getLocation(), player);
            event.setCancelled(true);
            return;
        }

        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        // Sneak + Right Click with Axe/Crowbar -> quietly pry off 1 plank
        if (existing != null && existing.planks > 0 && player.isSneaking() && isAxeOrCrowbar(hand)) {
            event.setCancelled(true);
            boolean isCrowbar = CustomItems.isCustomItem(hand, "crowbar");
            existing.planks--;
            existing.hp = existing.planks * cfg.barricadeHpPerPlank;
            double noise = isCrowbar ? 6.0 : 15.0;
            clicked.getWorld().playSound(clicked.getLocation(), Sound.BLOCK_WOOD_BREAK, 0.8f, 1.1f);
            noiseBus.emitNoise(player, clicked.getLocation(), noise);

            clicked.getWorld().dropItemNaturally(clicked.getLocation().add(0.5, 0.5, 0.5), new ItemStack(Material.OAK_PLANKS));
            if (existing.planks <= 0) {
                removeBarricade(existing);
                stateManager.get(player).pushToast(Component.text("Усі дошки знято.", NamedTextColor.YELLOW), 2000L);
            } else {
                persistAndSync(existing);
                stateManager.get(player).pushToast(Component.text("Знято 1 дошку (лишилось " + existing.planks + ").", NamedTextColor.YELLOW), 2000L);
            }
            return;
        }

        // Right-clicking with planks on a door or glass window -> fortify barricade
        if ((isDoor || isGlass) && hand != null && hand.getType().name().endsWith("_PLANKS")) {
            event.setCancelled(true);
            if (addPlankBarricade(clicked, player.getUniqueId())) {
                hand.subtract(1);
                BarricadeState updated = barricades.get(key);
                clicked.getWorld().playSound(clicked.getLocation(), Sound.BLOCK_WOOD_PLACE, 1.2f, 0.8f);
                clicked.getWorld().spawnParticle(Particle.BLOCK, clicked.getLocation().add(0.5, 1.0, 0.5),
                        10, 0.25, 0.3, 0.25, Material.OAK_PLANKS.createBlockData());
                noiseBus.emitNoise(player, clicked.getLocation(), 14.0);
                stateManager.get(player).pushToast(Component.text(
                        "Забарикадовано (" + updated.planks + "/" + cfg.barricadeMaxPlanks + " дощок)", NamedTextColor.GREEN), 2400L);
            } else {
                stateManager.get(player).pushToast(Component.text("Максимум дощок на прорізі (" + cfg.barricadeMaxPlanks + ").", NamedTextColor.GRAY), 2000L);
            }
            return;
        }

        // Prevent opening barricaded door normally (except owner or Squadmate on 1-2 plank barricade)
        if (isDoor && existing != null && existing.planks > 0) {
            boolean trusted = existing.ownerUuid != null && (existing.ownerUuid.equals(player.getUniqueId())
                    || (squadManager != null && squadManager.areSquadmates(player.getUniqueId(), existing.ownerUuid)));
            if (trusted && existing.planks <= 2) {
                return; // Allow owner / squadmate to slip through lightly-barricaded shared door
            }
            event.setCancelled(true);
            clicked.getWorld().playSound(clicked.getLocation(), Sound.BLOCK_WOOD_HIT, 0.9f, 0.6f);
            stateManager.get(player).pushToast(Component.text(
                    "Забито дошками (" + existing.planks + " шар.) — зніміть сокирою/ломом!", NamedTextColor.RED), 2400L);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreakBarricadedBlock(BlockBreakEvent event) {
        Block block = event.getBlock();
        String key = keyOf(block);
        BarricadeState st = barricades.get(key);
        if (st != null && st.planks > 0) {
            if (event.getPlayer().hasPermission("zomboid.admin") && event.getPlayer().getGameMode() == org.bukkit.GameMode.CREATIVE) {
                removeBarricade(st);
                return;
            }
            event.setCancelled(true);
            ItemStack hand = event.getPlayer().getInventory().getItemInMainHand();
            int dmg = isAxeOrCrowbar(hand) ? cfg.barricadePlayerAxeDamage : cfg.barricadePlayerHandDamage;
            damageBarricade(st, dmg, block.getLocation(), event.getPlayer());
        }
    }

    public void tryZombieBashNearby(Zombie z) {
        Location zLoc = z.getLocation();
        long now = System.currentTimeMillis();
        Block center = zLoc.getBlock();

        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    Block b = center.getRelative(dx, dy, dz);
                    if (!b.getType().name().endsWith("_DOOR") && !b.getType().name().contains("GLASS")) continue;
                    String key = keyOf(b);
                    BarricadeState st = barricades.get(key);
                    if (st != null && st.planks > 0) {
                        if (now - st.lastZombieBashAt < 1800L) return;
                        st.lastZombieBashAt = now;
                        z.swingMainHand();
                        damageBarricade(st, cfg.barricadeZombieHitDamage, b.getLocation(), null);
                        return;
                    }
                }
            }
        }
    }

    public void damageBarricade(BarricadeState st, int dmg, Location soundLoc, Player attacker) {
        st.hp -= dmg;
        soundLoc.getWorld().playSound(soundLoc, Sound.ENTITY_ZOMBIE_ATTACK_WOODEN_DOOR, 1.4f, 0.85f);
        soundLoc.getWorld().spawnParticle(Particle.BLOCK, soundLoc.clone().add(0.5, 1.0, 0.5),
                12, 0.3, 0.35, 0.3, Material.OAK_PLANKS.createBlockData());

        if (attacker != null) {
            noiseBus.emitNoise(attacker, soundLoc, cfg.barricadeRaidNoiseRadius);
        }

        int newPlanks = Math.max(0, (int) Math.ceil((double) st.hp / cfg.barricadeHpPerPlank));
        if (newPlanks < st.planks) {
            st.planks = newPlanks;
            soundLoc.getWorld().playSound(soundLoc, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 1.5f, 0.9f);
        }

        if (st.planks <= 0 || st.hp <= 0) {
            removeBarricade(st);
        } else {
            persistAndSync(st);
        }
    }

    private void persistAndSync(BarricadeState st) {
        db.upsertBarricade(new DatabaseManager.BarricadeRecord(
                st.blockKey, st.world, st.x, st.y, st.z, st.planks, st.hp, st.ownerUuid));
        syncDisplays(st);
    }

    private void removeBarricade(BarricadeState st) {
        barricades.remove(st.blockKey);
        db.deleteBarricade(st.blockKey);
        clearDisplays(st);
    }

    private void clearDisplays(BarricadeState st) {
        World w = Bukkit.getWorld(st.world);
        if (w == null) return;
        Location center = new Location(w, st.x + 0.5, st.y + 1.0, st.z + 0.5);
        for (Entity e : w.getNearbyEntities(center, 2.0, 2.5, 2.0)) {
            if (e instanceof BlockDisplay bd
                    && st.blockKey.equals(bd.getPersistentDataContainer().get(displayKey, PersistentDataType.STRING))) {
                bd.remove();
            }
        }
    }

    private void syncDisplays(BarricadeState st) {
        World w = Bukkit.getWorld(st.world);
        if (w == null) return;
        clearDisplays(st);

        Block base = w.getBlockAt(st.x, st.y, st.z);
        BlockFace facing = BlockFace.NORTH;
        if (base.getBlockData() instanceof Door door) {
            facing = door.getFacing();
        }

        float rotY = switch (facing) {
            case EAST, WEST -> (float) (Math.PI / 2.0);
            default -> 0.0f;
        };

        // Place up to 4 slanted horizontal oak planks across the door/window
        for (int i = 0; i < st.planks; i++) {
            double yOff = 0.35 + i * 0.42;
            Location spawnLoc = new Location(w, st.x + 0.5, st.y + yOff, st.z + 0.5);
            int idx = i;
            w.spawn(spawnLoc, BlockDisplay.class, bd -> {
                bd.setBlock(Material.OAK_PLANKS.createBlockData());
                bd.getPersistentDataContainer().set(displayKey, PersistentDataType.STRING, st.blockKey);
                float tilt = (idx % 2 == 0) ? 0.08f : -0.08f;
                Transformation tr = new Transformation(
                        new Vector3f(-0.48f, -0.10f, -0.14f),
                        new AxisAngle4f(rotY, 0f, 1f, 0f),
                        new Vector3f(0.96f, 0.22f, 0.28f),
                        new AxisAngle4f(tilt, 0f, 0f, 1f)
                );
                bd.setTransformation(tr);
            });
        }
    }

    private boolean isAxeOrCrowbar(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        return item.getType().name().endsWith("_AXE") || CustomItems.isCustomItem(item, "crowbar");
    }
}
