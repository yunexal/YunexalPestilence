package com.yunexal.zomboid.blocks;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;

import java.util.EnumSet;
import java.util.Set;

public class BlockRuleManager implements Listener {

    private final ZomboidConfig cfg;
    private final NoiseBus noiseBus;
    private final StateManager stateManager;
    private final Set<Material> breakableMaterials = EnumSet.noneOf(Material.class);
    private final Set<Material> placeableMaterials = EnumSet.noneOf(Material.class);

    public BlockRuleManager(ZomboidConfig cfg, NoiseBus noiseBus, StateManager stateManager) {
        this.cfg = cfg;
        this.noiseBus = noiseBus;
        this.stateManager = stateManager;
        initBreakables();
        initPlaceables();
    }

    private void initBreakables() {
        for (Material m : Material.values()) {
            String name = m.name();
            if (name.contains("LEAVES") || name.contains("GRASS") || name.contains("FERN")
                    || name.contains("FLOWER") || name.contains("TULIP") || name.contains("MUSHROOM")
                    || name.contains("VINE") || name.contains("SAPLING") || name.contains("ROOTS")
                    || name.contains("FUNGUS") || name.contains("SPROUTS") || name.contains("MOSS")
                    || name.equals("DEAD_BUSH") || name.equals("SUGAR_CANE") || name.equals("BAMBOO")
                    || name.equals("CACTUS") || name.equals("SEAGRASS") || name.equals("KELP")) {
                breakableMaterials.add(m);
            }
            if (name.equals("WHEAT") || name.equals("CARROTS") || name.equals("POTATOES")
                    || name.equals("BEETROOTS") || name.equals("PUMPKIN") || name.equals("MELON")
                    || name.equals("SWEET_BERRY_BUSH") || name.equals("COCOA") || name.equals("GRAVEL")) {
                breakableMaterials.add(m);
            }
            if (name.endsWith("_LOG") || name.endsWith("_WOOD") || name.endsWith("_STEM")
                    || name.endsWith("_HYPHAE") || name.endsWith("_PLANKS") || name.endsWith("_SLAB")
                    || name.endsWith("_STAIRS") || name.endsWith("_FENCE") || name.endsWith("_FENCE_GATE")
                    || name.endsWith("_DOOR") || name.endsWith("_TRAPDOOR")) {
                breakableMaterials.add(m);
            }
            if (name.contains("GLASS")) {
                breakableMaterials.add(m);
            }
            if (name.contains("TORCH") || name.contains("CAMPFIRE") || name.contains("LANTERN")
                    || name.contains("BED") || name.contains("CHEST") || name.contains("BARREL")
                    || name.contains("FURNACE") || name.contains("SMOKER") || name.contains("CAULDRON")
                    || name.equals("CRAFTING_TABLE") || name.equals("COBWEB") || name.equals("SNOW")) {
                breakableMaterials.add(m);
            }
        }
    }

    private void initPlaceables() {
        for (Material m : Material.values()) {
            String name = m.name();
            if (name.contains("TORCH") || name.contains("CAMPFIRE") || name.contains("LANTERN")
                    || name.contains("BED") || name.contains("CHEST") || name.contains("BARREL")
                    || name.contains("FURNACE") || name.contains("SMOKER") || name.contains("CAULDRON")
                    || name.equals("CRAFTING_TABLE") || name.equals("FARMLAND") || name.equals("OAK_FENCE")) {
                placeableMaterials.add(m);
            }
            if (name.contains("SEEDS") || name.equals("CARROT") || name.equals("POTATO")
                    || name.equals("BAMBOO") || name.equals("SUGAR_CANE") || name.contains("SAPLING")) {
                placeableMaterials.add(m);
            }
            if (name.endsWith("_PLANKS") || name.endsWith("_FENCE_GATE")) {
                placeableMaterials.add(m);
            }
        }
    }

    private boolean isInSafeOutpost(Block block) {
        if (!block.getWorld().getName().equals(cfg.worldName)) return false;
        double dx = block.getX() - cfg.borderCenterX;
        double dz = block.getZ() - cfg.borderCenterZ;
        return (dx * dx + dz * dz) <= (cfg.safeOutpostRadius * cfg.safeOutpostRadius);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission("zomboid.admin") || player.isOp()) return;

        Block block = event.getBlock();
        if (isInSafeOutpost(block)) {
            event.setCancelled(true);
            stateManager.get(player).pushToast(Component.text("Територія Карантинної Застави під охороною.", NamedTextColor.RED), 2200L);
            return;
        }

        Material mat = block.getType();
        if (mat.name().contains("GLASS")) {
            block.getWorld().playSound(block.getLocation(), Sound.BLOCK_GLASS_BREAK, 3.0f, 1.0f);
            stateManager.get(player).pushToast(Component.text("Брязкіт розбитого скла привернув мерців!", NamedTextColor.RED), 2800L);
            noiseBus.emitNoise(player, block.getLocation(), cfg.glassBreakRadius);
            return;
        }

        if (breakableMaterials.contains(mat)) {
            return;
        }

        event.setCancelled(true);
        block.getWorld().playSound(block.getLocation(), Sound.BLOCK_STONE_HIT, 1.0f, 0.8f);
        block.getWorld().spawnParticle(Particle.CRIT, block.getLocation().add(0.5, 0.5, 0.5), 5, 0.2, 0.2, 0.2, 0.05);
        stateManager.get(player).pushToast(Component.text("Споруди й скелі неруйнівні — шукайте лут у руїнах!", NamedTextColor.RED), 2500L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission("zomboid.admin") || player.isOp()) return;

        if (isInSafeOutpost(event.getBlock())) {
            event.setCancelled(true);
            stateManager.get(player).pushToast(Component.text("У межах Застави будівництво заборонено.", NamedTextColor.RED), 2200L);
            return;
        }

        Material mat = event.getBlock().getType();
        if (placeableMaterials.contains(mat)) {
            return;
        }

        event.setCancelled(true);
        stateManager.get(player).pushToast(Component.text("Капітальне будівництво заборонено карантинним статутом.", NamedTextColor.RED), 2400L);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFillRawWaterBottle(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.GLASS_BOTTLE) return;

        Player player = event.getPlayer();
        if (player.isSneaking()) return; // Sneak+RMB throws bottle decoy instead

        RayTraceResult hit = player.rayTraceBlocks(4.5, org.bukkit.FluidCollisionMode.ALWAYS);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlock().getType() != Material.WATER) {
            return;
        }

        event.setCancelled(true);
        item.subtract(1);
        player.getInventory().addItem(CustomItems.createRawWater())
                .values().forEach(l -> player.getWorld().dropItemNaturally(player.getLocation(), l));
        player.playSound(player.getLocation(), Sound.ITEM_BOTTLE_FILL, 1.0f, 1.0f);
        stateManager.get(player).pushToast(Component.text("Набрано сиру воду — прокип'ятіть перед вживанням!", NamedTextColor.YELLOW), 2600L);
    }
}
