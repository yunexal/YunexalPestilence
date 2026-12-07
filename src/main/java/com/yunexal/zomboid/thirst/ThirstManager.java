package com.yunexal.zomboid.thirst;

import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.type.Campfire;
import org.bukkit.block.data.type.Furnace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Random;

public class ThirstManager extends BukkitRunnable implements Listener {

    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final Random random = new Random();

    public ThirstManager(ZomboidConfig cfg, StateManager stateManager) {
        this.cfg = cfg;
        this.stateManager = stateManager;
    }

    public double getThirst(Player player) {
        return stateManager.get(player).thirst;
    }

    public void setThirst(Player player, double value) {
        stateManager.get(player).thirst = Math.max(0.0, Math.min(100.0, value));
    }

    @Override
    public void run() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead() || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
                    || player.getWorld().getName().equals(cfg.spawnWorldName)) {
                continue;
            }

            PlayerSurvivalState st = stateManager.get(player);
            double drain = cfg.thirstBaseDrain;
            if (player.isSprinting()) drain += cfg.thirstSprintBonus;

            ItemStack chest = player.getInventory().getChestplate();
            if (chest != null && (chest.getType().name().contains("IRON") || chest.getType().name().contains("CHAINMAIL")
                    || chest.getType().name().contains("DIAMOND") || chest.getType().name().contains("NETHERITE"))) {
                drain += cfg.thirstHeavyArmorBonus;
            }
            if (st.temperature > 80.0) {
                drain += 0.03;
            }

            st.thirst = Math.max(0.0, st.thirst - drain);

            if (st.thirst <= 15.0) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, false, false, false));
                if (st.thirst <= 0.0) {
                    player.damage(1.0);
                    st.pushToast(Component.text("Зневоднення! Організм гине без води!", NamedTextColor.DARK_RED), 2400L);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        ItemStack item = event.getItem();
        if (item.getType() != Material.POTION) return;

        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);

        if (CustomItems.isCustomItem(item, "herbal_tea")) {
            return; // Handled cleanly by MedicalManager
        }

        if (CustomItems.isCustomItem(item, "boiled_water")) {
            st.thirst = Math.min(100.0, st.thirst + cfg.boiledWaterRestore);
            st.pushToast(Component.text("Ви випили кип'ячену воду (+45% спраги).", NamedTextColor.AQUA), 2500L);
            return;
        }

        PotionMeta meta = (PotionMeta) item.getItemMeta();
        if (CustomItems.isCustomItem(item, "raw_water") || (meta != null && meta.getBasePotionType() == PotionType.WATER)) {
            st.thirst = Math.min(100.0, st.thirst + cfg.rawWaterRestore);
            player.sendMessage(Component.text("Ви випили сиру некип'ячену воду...", NamedTextColor.YELLOW));

            if (random.nextInt(100) < 45) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 300, 1));
                player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 100, 0));
                player.sendMessage(Component.text("Вода була заражена бацилами! Почалася дизентерія.", NamedTextColor.RED));
            }
            if (st.plagueStage == 0 && random.nextInt(100) < 20) {
                st.plagueStage = 1;
                st.plagueTimer = 0;
                player.sendMessage(Component.text("Чумні бацили з брудної води проникли в кров...", NamedTextColor.DARK_RED));
            }
        }
    }

    @EventHandler
    public void onBoilOrSterilize(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!event.hasItem() || !event.hasBlock()) return;

        ItemStack item = event.getItem();
        Block block = event.getClickedBlock();
        if (item == null || block == null) return;

        boolean isRawWater = isRawWaterBottle(item);
        boolean isDirtyBandage = CustomItems.isCustomItem(item, "dirty_bandage");
        if (!isRawWater && !isDirtyBandage) return;

        Player player = event.getPlayer();

        // Check active heat source
        boolean validHeat = false;
        boolean consumeCauldronWater = false;

        if ((block.getType() == Material.CAMPFIRE || block.getType() == Material.SOUL_CAMPFIRE)
                && block.getBlockData() instanceof Campfire cf) {
            if (!cf.isLit()) {
                stateManager.get(player).pushToast(Component.text("Багаття згасло — розпаліть його для кип'ятіння!", NamedTextColor.RED), 2400L);
                event.setCancelled(true);
                return;
            }
            validHeat = true;
        } else if ((block.getType() == Material.FURNACE || block.getType() == Material.SMOKER || block.getType() == Material.BLAST_FURNACE)
                && block.getBlockData() instanceof Furnace fn) {
            if (!fn.isLit()) {
                stateManager.get(player).pushToast(Component.text("Піч холодна! Запаліть вогонь у печі.", NamedTextColor.RED), 2400L);
                event.setCancelled(true);
                return;
            }
            validHeat = true;
        } else if (block.getType() == Material.WATER_CAULDRON && block.getBlockData() instanceof Levelled lvl) {
            Block below = block.getRelative(BlockFace.DOWN);
            boolean heatedBelow = below.getType() == Material.FIRE || below.getType() == Material.SOUL_FIRE
                    || below.getType() == Material.LAVA || below.getType() == Material.MAGMA_BLOCK
                    || ((below.getType() == Material.CAMPFIRE || below.getType() == Material.SOUL_CAMPFIRE)
                    && below.getBlockData() instanceof Campfire cf && cf.isLit());
            if (!heatedBelow) {
                stateManager.get(player).pushToast(Component.text("Під казаном немає вогню! Розведіть багаття під ним.", NamedTextColor.RED), 2500L);
                event.setCancelled(true);
                return;
            }
            if (lvl.getLevel() <= 0) {
                stateManager.get(player).pushToast(Component.text("Казан порожній — наберіть води!", NamedTextColor.RED), 2200L);
                event.setCancelled(true);
                return;
            }
            validHeat = true;
            consumeCauldronWater = true;
        } else if (block.getType() == Material.CAULDRON) {
            stateManager.get(player).pushToast(Component.text("У казані немає води!", NamedTextColor.RED), 2200L);
            event.setCancelled(true);
            return;
        }

        if (!validHeat) return;

        event.setCancelled(true);
        if (isDirtyBandage && block.getType() != Material.WATER_CAULDRON) {
            stateManager.get(player).pushToast(Component.text("Брудну пов'язку треба виварити в казані з окропом над вогнем!", NamedTextColor.YELLOW), 2500L);
            return;
        }

        item.subtract(1);
        ItemStack result = isRawWater ? CustomItems.createBoiledWater() : CustomItems.createCleanBandage();
        player.getInventory().addItem(result).values().forEach(l -> player.getWorld().dropItemNaturally(player.getLocation(), l));

        if (consumeCauldronWater && block.getBlockData() instanceof Levelled lvl) {
            int next = lvl.getLevel() - 1;
            if (next <= 0) {
                block.setType(Material.CAULDRON);
            } else {
                lvl.setLevel(next);
                block.setBlockData(lvl);
            }
        }

        block.getWorld().playSound(block.getLocation(), Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP, 1.0f, 0.9f);
        block.getWorld().playSound(block.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.6f, 1.3f);
        block.getWorld().spawnParticle(Particle.CLOUD, block.getLocation().add(0.5, 1.0, 0.5), 10, 0.2, 0.15, 0.2, 0.02);

        if (isRawWater) {
            player.sendMessage(Component.text("Ви прокип'ятили воду на вогні. Вона чиста та придатна для пиття.", NamedTextColor.GREEN));
        } else {
            player.sendMessage(Component.text("Ви виварили брудну пов'язку в окропі!", NamedTextColor.GREEN));
        }
    }

    private boolean isRawWaterBottle(ItemStack item) {
        if (item.getType() != Material.POTION) return false;
        if (CustomItems.isCustomItem(item, "boiled_water") || CustomItems.isCustomItem(item, "herbal_tea")) return false;
        if (CustomItems.isCustomItem(item, "raw_water")) return true;
        return item.getItemMeta() instanceof PotionMeta pm && pm.getBasePotionType() == PotionType.WATER;
    }
}
