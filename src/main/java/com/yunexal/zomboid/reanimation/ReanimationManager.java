package com.yunexal.zomboid.reanimation;

import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import com.yunexal.zomboid.storage.DatabaseManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Husk;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ReanimationManager implements Listener {

    private final Plugin plugin;
    private final StateManager stateManager;
    private final DatabaseManager db;
    private final NamespacedKey corpseOwnerKey;
    private final Map<UUID, List<ItemStack>> zombieLootBags = new ConcurrentHashMap<>();

    public ReanimationManager(Plugin plugin, StateManager stateManager, DatabaseManager db) {
        this.plugin = plugin;
        this.stateManager = stateManager;
        this.db = db;
        this.corpseOwnerKey = new NamespacedKey(plugin, "zomboid_corpse_owner");
    }

    public void loadFromDb() {
        zombieLootBags.clear();
        for (DatabaseManager.CorpseRecord rec : db.loadAllCorpses()) {
            zombieLootBags.put(rec.mobUuid(), rec.items());
        }
    }

    public void giveStarterPack(Player player) {
        PlayerInventory inv = player.getInventory();
        inv.addItem(CustomItems.createCleanBandage());
        inv.addItem(CustomItems.createBoiledWater());
        if (!inv.contains(org.bukkit.Material.BOOK)) {
            inv.addItem(CustomItems.createMedicalManual());
        }
        if (!inv.contains(org.bukkit.Material.COMPASS)) {
            inv.addItem(new ItemStack(org.bukkit.Material.COMPASS));
        }
        player.sendMessage(Component.text("[Zomboid] ", NamedTextColor.DARK_GREEN)
                .append(Component.text("Ви отримали Кодекс Вижившого та Компас Загону. Анатомія: ", NamedTextColor.GRAY))
                .append(Component.text("/health", NamedTextColor.GOLD))
                .append(Component.text(" | Навички: ", NamedTextColor.GRAY))
                .append(Component.text("/skills", NamedTextColor.GOLD))
                .append(Component.text(" | Загін: ", NamedTextColor.GRAY))
                .append(Component.text("/squad", NamedTextColor.GOLD)));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFirstJoinStarter(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);
        if (!st.starterGiven) {
            st.starterGiven = true;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) giveStarterPack(player);
            }, 20L);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawnStarter(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) giveStarterPack(player);
        }, 10L);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        PlayerSurvivalState st = stateManager.get(player);

        boolean infected = st.plagueStage > 0;
        boolean killedByEntity = player.getKiller() != null
                || (player.getLastDamageCause() != null && player.getLastDamageCause().getEntity() instanceof LivingEntity);

        if (infected || killedByEntity || hasNonEmptyLoot(player)) {
            List<ItemStack> storageLoot = extractAndClearLoot(player, event.getDrops());
            spawnCorpseZombie(player, player.getLocation(), storageLoot);
            Bukkit.broadcast(Component.text("[Zomboid] ", NamedTextColor.DARK_RED)
                    .append(Component.text(player.getName(), NamedTextColor.RED))
                    .append(Component.text(" загинув і піднявся як заражений мрець зі своїм спорядженням!", NamedTextColor.GRAY)));
        }

        st.resetOnDeath();
        db.savePlayerState(st);
    }

    public void reanimateCombatLogger(Player player) {
        PlayerSurvivalState st = stateManager.get(player);
        List<ItemStack> storageLoot = new ArrayList<>();
        PlayerInventory inv = player.getInventory();
        for (ItemStack item : inv.getStorageContents()) {
            if (item != null && !item.getType().isAir()) {
                storageLoot.add(item.clone());
            }
        }
        spawnCorpseZombie(player, player.getLocation(), storageLoot);
        inv.clear();
        inv.setArmorContents(new ItemStack[4]);
        inv.setItemInOffHand(null);
        player.setHealth(0.0);

        st.resetOnDeath();
        db.savePlayerState(st);
        Bukkit.broadcast(Component.text("[Zomboid] ", NamedTextColor.DARK_RED)
                .append(Component.text(player.getName(), NamedTextColor.RED))
                .append(Component.text(" втік під час небезпеки та обернувся на ходячого мерця!", NamedTextColor.GRAY)));
    }

    private boolean hasNonEmptyLoot(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && !item.getType().isAir()) return true;
        }
        return false;
    }

    private List<ItemStack> extractAndClearLoot(Player player, List<ItemStack> drops) {
        List<ItemStack> saved = new ArrayList<>();
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item != null && !item.getType().isAir()) {
                saved.add(item.clone());
            }
        }
        drops.clear();
        return saved;
    }

    private void spawnCorpseZombie(Player player, Location deathLoc, List<ItemStack> storageLoot) {
        PlayerInventory inv = player.getInventory();
        ItemStack helm = inv.getHelmet() != null ? inv.getHelmet().clone() : null;
        ItemStack chest = inv.getChestplate() != null ? inv.getChestplate().clone() : null;
        ItemStack legs = inv.getLeggings() != null ? inv.getLeggings().clone() : null;
        ItemStack boots = inv.getBoots() != null ? inv.getBoots().clone() : null;
        ItemStack mainHand = inv.getItemInMainHand().clone();
        ItemStack offHand = inv.getItemInOffHand().clone();

        Husk undead = (Husk) deathLoc.getWorld().spawnEntity(deathLoc, EntityType.HUSK);
        undead.customName(Component.text("Заражений " + player.getName(), NamedTextColor.DARK_RED));
        undead.setCustomNameVisible(true);
        undead.setCanPickupItems(false);
        undead.setRemoveWhenFarAway(false);
        undead.setPersistent(true);
        undead.getPersistentDataContainer().set(corpseOwnerKey, PersistentDataType.STRING, player.getUniqueId().toString());

        if (undead.getAttribute(Attribute.MAX_HEALTH) != null) {
            undead.getAttribute(Attribute.MAX_HEALTH).setBaseValue(42.0);
            undead.setHealth(42.0);
        }
        if (undead.getAttribute(Attribute.MOVEMENT_SPEED) != null) {
            undead.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(0.28);
        }

        EntityEquipment eq = undead.getEquipment();
        if (eq != null) {
            eq.setHelmet(helm);
            eq.setChestplate(chest);
            eq.setLeggings(legs);
            eq.setBoots(boots);
            eq.setItemInMainHand(mainHand);
            eq.setItemInOffHand(offHand);

            eq.setHelmetDropChance(1.0f);
            eq.setChestplateDropChance(1.0f);
            eq.setLeggingsDropChance(1.0f);
            eq.setBootsDropChance(1.0f);
            eq.setItemInMainHandDropChance(1.0f);
            eq.setItemInOffHandDropChance(1.0f);
        }

        zombieLootBags.put(undead.getUniqueId(), storageLoot);
        db.saveCorpse(undead.getUniqueId(), player.getUniqueId(), player.getName(),
                deathLoc.getWorld().getName(), deathLoc.getX(), deathLoc.getY(), deathLoc.getZ(), storageLoot);
    }

    @EventHandler
    public void onZombieDeath(EntityDeathEvent event) {
        UUID mobId = event.getEntity().getUniqueId();
        List<ItemStack> loot = zombieLootBags.remove(mobId);
        if (loot != null) {
            db.deleteCorpse(mobId);
            Location loc = event.getEntity().getLocation();
            for (ItemStack item : loot) {
                if (item != null && !item.getType().isAir()) {
                    loc.getWorld().dropItemNaturally(loc, item);
                }
            }
        }
    }
}
