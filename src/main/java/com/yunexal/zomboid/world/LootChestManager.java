package com.yunexal.zomboid.world;

import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.StateManager;
import com.yunexal.zomboid.storage.DatabaseManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

public class LootChestManager implements Listener {

    public enum LootProfile {
        MEDICAL, ARMORY, TAVERN, CAMP, CHURCH, CARAVAN
    }

    public static final class TrackedContainer {
        public final String blockKey;
        public final String world;
        public final int x, y, z;
        public final LootProfile profile;
        public long lastLootedAt;

        public TrackedContainer(String blockKey, String world, int x, int y, int z, LootProfile profile, long lastLootedAt) {
            this.blockKey = blockKey;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.profile = profile;
            this.lastLootedAt = lastLootedAt;
        }
    }

    private final ZomboidConfig cfg;
    private final DatabaseManager db;
    private final StateManager stateManager;
    private final Map<String, TrackedContainer> containers = new ConcurrentHashMap<>();
    private final Random random = new Random();

    public LootChestManager(ZomboidConfig cfg, DatabaseManager db, StateManager stateManager) {
        this.cfg = cfg;
        this.db = db;
        this.stateManager = stateManager;
    }

    public void loadFromDb() {
        containers.clear();
        for (DatabaseManager.LootContainerRecord r : db.loadAllLootContainers()) {
            try {
                LootProfile p = LootProfile.valueOf(r.profile());
                containers.put(r.blockKey(), new TrackedContainer(r.blockKey(), r.world(), r.x(), r.y(), r.z(), p, r.lastLootedAt()));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public static String keyOf(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    public void registerContainer(Block block, LootProfile profile) {
        String key = keyOf(block);
        TrackedContainer tc = new TrackedContainer(key, block.getWorld().getName(), block.getX(), block.getY(), block.getZ(), profile, 0L);
        containers.put(key, tc);
        db.upsertLootContainer(new DatabaseManager.LootContainerRecord(
                key, tc.world, tc.x, tc.y, tc.z, profile.name(), 0L));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpenLootContainer(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        InventoryHolder holder = event.getInventory().getHolder();
        if (!(holder instanceof BlockState state)) return;

        Block block = state.getBlock();
        String key = keyOf(block);
        TrackedContainer tc = containers.get(key);
        if (tc == null) return;

        long now = System.currentTimeMillis();
        long respawnMs = cfg.lootRespawnSeconds * 1000L;

        if (tc.lastLootedAt == 0L) {
            // First loot roll ever
            fillInventory(event.getInventory(), tc.profile);
            tc.lastLootedAt = now;
            db.upsertLootContainer(new DatabaseManager.LootContainerRecord(key, tc.world, tc.x, tc.y, tc.z, tc.profile.name(), now));
            player.getWorld().playSound(block.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.9f, 0.85f);
            return;
        }

        if (now - tc.lastLootedAt >= respawnMs && isEmpty(event.getInventory())) {
            fillInventory(event.getInventory(), tc.profile);
            tc.lastLootedAt = now;
            db.upsertLootContainer(new DatabaseManager.LootContainerRecord(key, tc.world, tc.x, tc.y, tc.z, tc.profile.name(), now));
            stateManager.get(player).pushToast(Component.text("Ви знайшли свіжий припас у тайнику!", NamedTextColor.GREEN), 2200L);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreakLootContainer(BlockBreakEvent event) {
        String key = keyOf(event.getBlock());
        if (containers.containsKey(key) && !event.getPlayer().hasPermission("zomboid.admin")) {
            event.setCancelled(true);
            stateManager.get(event.getPlayer()).pushToast(Component.text("Цей старовинний тайник вмурований у споруду.", NamedTextColor.GRAY), 2000L);
        }
    }

    private boolean isEmpty(Inventory inv) {
        for (ItemStack item : inv.getContents()) {
            if (item != null && !item.getType().isAir()) return false;
        }
        return true;
    }

    public void fillInventory(Inventory inv, LootProfile profile) {
        inv.clear();
        int count = switch (profile) {
            case CARAVAN -> 5 + random.nextInt(4);
            case ARMORY, MEDICAL -> 3 + random.nextInt(3);
            default -> 2 + random.nextInt(3);
        };
        for (int i = 0; i < count; i++) {
            int slot = random.nextInt(inv.getSize());
            if (inv.getItem(slot) == null) {
                inv.setItem(slot, rollItem(profile));
            }
        }
    }

    private ItemStack rollItem(LootProfile profile) {
        int r = random.nextInt(100);
        return switch (profile) {
            case MEDICAL -> {
                if (r < 25) yield CustomItems.createDirtyBandage();
                if (r < 48) yield CustomItems.createCleanBandage();
                if (r < 68) yield CustomItems.createHerbalPoultice();
                if (r < 82) yield CustomItems.createSplint();
                if (r < 92) yield CustomItems.createBoiledWater();
                yield CustomItems.createHerbalTea();
            }
            case ARMORY -> {
                if (r < 24) yield withAmount(CustomItems.createIronScrap(), 1 + random.nextInt(3));
                if (r < 40) yield damagedTool(Material.IRON_AXE, 0.45);
                if (r < 54) yield damagedTool(Material.STONE_SWORD, 0.35);
                if (r < 68) yield damagedTool(Material.CROSSBOW, 0.5);
                if (r < 82) yield new ItemStack(Material.ARROW, 3 + random.nextInt(6));
                if (r < 92) yield damagedTool(Material.CHAINMAIL_CHESTPLATE, 0.55);
                yield CustomItems.createCrowbar();
            }
            case TAVERN -> {
                if (r < 22) yield new ItemStack(Material.BREAD, 1 + random.nextInt(2));
                if (r < 42) yield new ItemStack(Material.BAKED_POTATO, 1 + random.nextInt(3));
                if (r < 56) yield new ItemStack(Material.GLASS_BOTTLE, 1 + random.nextInt(2));
                if (r < 72) yield CustomItems.createRawWater();
                if (r < 85) yield CustomItems.createMoonshine();
                yield CustomItems.createBoiledWater();
            }
            case CHURCH -> {
                if (r < 25) yield CustomItems.createCleanBandage();
                if (r < 45) yield CustomItems.createHerbalPoultice();
                if (r < 65) yield CustomItems.createSignalTorch();
                if (r < 80) yield new ItemStack(Material.PAPER, 2 + random.nextInt(3));
                yield CustomItems.createHerbalTea();
            }
            case CAMP -> {
                if (r < 25) yield new ItemStack(Material.COAL, 1 + random.nextInt(3));
                if (r < 45) yield new ItemStack(Material.FLINT, 1 + random.nextInt(2));
                if (r < 62) yield new ItemStack(Material.STRING, 2 + random.nextInt(3));
                if (r < 80) yield CustomItems.createDirtyBandage();
                if (r < 92) yield CustomItems.createDecoyStone();
                yield new ItemStack(Material.LEATHER_BOOTS);
            }
            case CARAVAN -> {
                if (r < 20) yield withAmount(CustomItems.createIronScrap(), 3 + random.nextInt(4));
                if (r < 36) yield CustomItems.createCleanBandage();
                if (r < 50) yield CustomItems.createHerbalTea();
                if (r < 64) yield CustomItems.createMoonshine();
                if (r < 76) yield CustomItems.createCrowbar();
                if (r < 88) yield damagedTool(Material.CROSSBOW, 0.25);
                yield new ItemStack(Material.ARROW, 8 + random.nextInt(8));
            }
        };
    }

    private ItemStack withAmount(ItemStack stack, int amount) {
        stack.setAmount(amount);
        return stack;
    }

    private ItemStack damagedTool(Material mat, double wearFraction) {
        ItemStack stack = new ItemStack(mat);
        if (stack.getItemMeta() instanceof Damageable dmg) {
            int max = mat.getMaxDurability();
            if (max > 0) {
                dmg.setDamage((int) (max * wearFraction));
                stack.setItemMeta(dmg);
            }
        }
        return stack;
    }
}
