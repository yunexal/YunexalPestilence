package com.yunexal.zomboid.acoustics;

import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.ThrowableProjectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ArmorAcousticsManager implements Listener {

    private final ZomboidConfig cfg;
    private final NoiseBus noiseBus;
    private final StateManager stateManager;
    private final NamespacedKey decoyKey;
    private final Map<UUID, Long> lastArmorNoise = new ConcurrentHashMap<>();
    private final Random random = new Random();

    public ArmorAcousticsManager(Plugin plugin, ZomboidConfig cfg, NoiseBus noiseBus, StateManager stateManager) {
        this.cfg = cfg;
        this.noiseBus = noiseBus;
        this.stateManager = stateManager;
        this.decoyKey = new NamespacedKey(plugin, "zomboid_decoy_type");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) return;

        Player player = event.getPlayer();
        int heavyPieces = getHeavyArmorCount(player);

        // Full heavy armor still makes faint metallic noise even while sneaking if moving fast? Allow pure sneaking silence except 4 pieces
        if (player.isSneaking() && heavyPieces < 4) return;

        long now = System.currentTimeMillis();
        Long last = lastArmorNoise.get(player.getUniqueId());

        if (heavyPieces > 0) {
            long cooldown = player.isSprinting() ? 800L : 1700L;
            if (last == null || now - last >= cooldown) {
                lastArmorNoise.put(player.getUniqueId(), now);

                double radius = player.isSprinting()
                        ? (cfg.armorSprintBase + heavyPieces * cfg.armorSprintPerPiece)
                        : (cfg.armorWalkBase + heavyPieces * cfg.armorWalkPerPiece);
                if (player.isSneaking()) radius *= 0.45;

                float volume = player.isSprinting() ? 0.9f : 0.35f;
                player.getWorld().playSound(player.getLocation(), Sound.BLOCK_CHAIN_STEP, volume, 0.8f);
                noiseBus.emitNoise(player, player.getLocation(), radius);

                if (player.isSprinting() && heavyPieces >= 3 && random.nextInt(10) < 3) {
                    PlayerSurvivalState st = stateManager.get(player);
                    st.pushToast(Component.text("Брязкіт заліза котиться луною!", NamedTextColor.RED), 2200L);
                }
            }
        }

        if (player.isSneaking()) return;

        Block below = player.getLocation().subtract(0, 0.2, 0).getBlock();
        String name = below.getType().name();
        boolean isCreaky = name.contains("PLANKS") || name.contains("BAMBOO") || name.contains("LEAVES") || name.contains("LOG");

        if (isCreaky && random.nextInt(100) < cfg.creakChancePercent) {
            Location loc = player.getLocation();
            loc.getWorld().playSound(loc, Sound.BLOCK_WOOD_STEP, 0.8f, 0.7f);
            noiseBus.emitNoise(player, loc, cfg.creakRadius);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBowShoot(EntityShootBowEvent event) {
        if (event.getEntity() instanceof Player player) {
            noiseBus.emitNoise(player, player.getLocation(), cfg.bowShootRadius);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChopWood(BlockBreakEvent event) {
        String name = event.getBlock().getType().name();
        if (name.endsWith("_LOG") || name.endsWith("_PLANKS") || name.endsWith("_DOOR")) {
            noiseBus.emitNoise(event.getPlayer(), event.getBlock().getLocation(), cfg.chopWoodRadius);
        }
    }

    @EventHandler
    public void onThrowDecoy(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        ItemStack item = event.getItem();
        if (item == null) return;

        boolean isStone = CustomItems.isCustomItem(item, "decoy_stone");
        boolean isBottle = item.getType() == Material.GLASS_BOTTLE;
        if (!isStone && !isBottle) return;

        // Avoid blocking block interactions on chests/doors/cauldrons unless air click or sneaking
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && !event.getPlayer().isSneaking()) {
            Block clicked = event.getClickedBlock();
            if (clicked != null && (clicked.getType().name().contains("CHEST")
                    || clicked.getType().name().contains("BARREL")
                    || clicked.getType().name().contains("DOOR")
                    || clicked.getType().name().contains("CAULDRON")
                    || clicked.getType() == Material.WATER)) {
                return;
            }
        }

        event.setCancelled(true);
        Player player = event.getPlayer();
        item.subtract(1);

        Snowball proj = player.launchProjectile(Snowball.class);
        proj.setVelocity(player.getLocation().getDirection().multiply(isStone ? 1.35 : 1.15));
        if (proj instanceof ThrowableProjectile tp) {
            tp.setItem(new ItemStack(isStone ? Material.COBBLESTONE : Material.GLASS_BOTTLE));
        }
        proj.getPersistentDataContainer().set(decoyKey, PersistentDataType.STRING, isStone ? "stone" : "bottle");
        player.playSound(player.getLocation(), Sound.ENTITY_SNOWBALL_THROW, 0.8f, 0.7f);
    }

    @EventHandler
    public void onDecoyHit(ProjectileHitEvent event) {
        Projectile proj = event.getEntity();
        String type = proj.getPersistentDataContainer().get(decoyKey, PersistentDataType.STRING);
        if (type == null) return;

        Location loc = proj.getLocation();
        if ("bottle".equals(type)) {
            loc.getWorld().playSound(loc, Sound.BLOCK_GLASS_BREAK, 2.2f, 1.0f);
            loc.getWorld().spawnParticle(Particle.BLOCK, loc, 14, 0.25, 0.25, 0.25, Material.GLASS.createBlockData());
            noiseBus.emitNoise(null, loc, cfg.decoyBottleRadius);
        } else {
            loc.getWorld().playSound(loc, Sound.BLOCK_STONE_BREAK, 1.8f, 0.85f);
            loc.getWorld().spawnParticle(Particle.BLOCK, loc, 10, 0.2, 0.2, 0.2, Material.COBBLESTONE.createBlockData());
            noiseBus.emitNoise(null, loc, cfg.decoyStoneRadius);
        }
    }

    private int getHeavyArmorCount(Player player) {
        int count = 0;
        for (ItemStack item : player.getInventory().getArmorContents()) {
            if (item != null && !item.getType().isAir()) {
                String mat = item.getType().name();
                if (mat.contains("IRON") || mat.contains("CHAINMAIL") || mat.contains("DIAMOND") || mat.contains("NETHERITE")) {
                    count++;
                }
            }
        }
        return count;
    }
}
