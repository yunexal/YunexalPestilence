package com.yunexal.zomboid.squad;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.items.CustomItems;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class SquadManager extends BukkitRunnable implements Listener, TabExecutor {

    public static final class Squad {
        public final String name;
        public UUID leader;
        public final Set<UUID> members = ConcurrentHashMap.newKeySet();

        public Squad(String name, UUID leader) {
            this.name = name;
            this.leader = leader;
            this.members.add(leader);
        }
    }

    private final Plugin plugin;
    private final ZomboidConfig cfg;
    private final StateManager stateManager;
    private final NoiseBus noiseBus;

    private final Map<UUID, Squad> playerSquads = new ConcurrentHashMap<>();
    private final Map<UUID, String> pendingInvites = new ConcurrentHashMap<>();
    private final Map<String, Squad> squadsByName = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> compassTarget = new ConcurrentHashMap<>();
    private final Map<UUID, Long> downedUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> downedProgress = new ConcurrentHashMap<>();

    public SquadManager(Plugin plugin, ZomboidConfig cfg, StateManager stateManager, NoiseBus noiseBus) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.stateManager = stateManager;
        this.noiseBus = noiseBus;
    }

    public Squad getSquad(UUID uuid) {
        return uuid == null ? null : playerSquads.get(uuid);
    }

    public String getSquadName(UUID uuid) {
        Squad s = getSquad(uuid);
        return s != null ? s.name : "Одинак";
    }

    public boolean areSquadmates(UUID a, UUID b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        Squad sa = playerSquads.get(a);
        return sa != null && sa.members.contains(b);
    }

    public List<Player> getOnlineSquadmates(Player player) {
        Squad s = playerSquads.get(player.getUniqueId());
        if (s == null) return Collections.singletonList(player);
        List<Player> list = new ArrayList<>();
        for (UUID id : s.members) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) {
                list.add(p);
            }
        }
        return list;
    }

    public boolean isDowned(UUID uuid) {
        Long until = downedUntil.get(uuid);
        return until != null && until > System.currentTimeMillis();
    }

    @Override
    public void run() {
        long now = System.currentTimeMillis();

        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID uid = player.getUniqueId();

            // 1. Update Squad Tracker Compass target
            UUID targetId = compassTarget.get(uid);
            if (targetId != null) {
                Player mate = Bukkit.getPlayer(targetId);
                if (mate != null && mate.isOnline() && mate.getWorld().equals(player.getWorld()) && areSquadmates(uid, targetId)) {
                    player.setCompassTarget(mate.getLocation());
                }
            }

            // 2. Process Knockdown / Downed state
            Long until = downedUntil.get(uid);
            if (until != null) {
                if (player.isDead() || !player.getWorld().getName().equals(cfg.worldName)) {
                    downedUntil.remove(uid);
                    downedProgress.remove(uid);
                    continue;
                }
                if (now >= until) {
                    downedUntil.remove(uid);
                    downedProgress.remove(uid);
                    player.sendMessage(Component.text("[Zomboid] Ви стекли кров'ю, не дочекавшись допомоги...", NamedTextColor.DARK_RED));
                    player.setHealth(0.0);
                    continue;
                }
                int remSec = (int) ((until - now) / 1000L) + 1;
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 35, 4, false, false, false));
                player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 45, 0, false, false, false));
                player.getWorld().spawnParticle(
                        Particle.DUST,
                        player.getLocation().add(0, 0.5, 0),
                        5, 0.25, 0.15, 0.25,
                        new Particle.DustOptions(Color.fromRGB(180, 10, 10), 1.4f)
                );
                stateManager.get(player).pushToast(
                        Component.text("ПРИ СМЕРТІ (" + remSec + "с) — чекайте на допомогу загону!", NamedTextColor.RED),
                        1200L
                );
            }
        }
    }

    // ==================== FRIENDLY FIRE & KNOCKDOWN MECHANICS ====================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFriendlyFire(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Player attacker = extractAttacker(event.getDamager());
        if (attacker != null && !attacker.equals(victim) && areSquadmates(attacker.getUniqueId(), victim.getUniqueId())) {
            event.setCancelled(true);
            stateManager.get(attacker).pushToast(Component.text("Це учасник вашого загону!", NamedTextColor.YELLOW), 1400L);
            return;
        }
        // Prevent downed players from dealing melee/ranged damage
        if (attacker != null && isDowned(attacker.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLethalDamageKnockdown(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (!player.getWorld().getName().equals(cfg.worldName)) return;

        UUID uid = player.getUniqueId();
        if (isDowned(uid)) {
            // While downed, ignore minor ticks unless finished off by heavy blows
            if (event.getFinalDamage() < 3.5) {
                event.setCancelled(true);
            }
            return;
        }

        if (player.getHealth() - event.getFinalDamage() > 0.0) return;

        PlayerSurvivalState st = stateManager.get(player);
        if (st.plagueStage >= 4) return; // Terminal plague cannot be revived

        if (!hasLivingSquadmateNearby(player)) return;

        // Enter Downed / Knockdown state instead of instant death!
        event.setCancelled(true);
        player.setHealth(2.0);
        downedUntil.put(uid, System.currentTimeMillis() + 25_000L);
        downedProgress.put(uid, 0);

        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT, 1.2f, 0.6f);
        for (Entity nearby : player.getNearbyEntities(20, 10, 20)) {
            if (nearby instanceof Mob mob && player.equals(mob.getTarget())) {
                mob.setTarget(null);
            }
        }

        Location loc = player.getLocation();
        broadcastToSquad(getSquad(uid), Component.text("[ЗАГІН] ", NamedTextColor.RED, TextDecoration.BOLD)
                .append(Component.text(player.getName() + " важко поранений біля (" + loc.getBlockX() + ", " + loc.getBlockZ() + ")! ", NamedTextColor.YELLOW))
                .append(Component.text("ПКМ пов'язкою або Shift+ПКМ рукою, щоб підняти (25с)!", NamedTextColor.GREEN)));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onZombieTargetDowned(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() instanceof Player p && isDowned(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDownedDeath(PlayerDeathEvent event) {
        UUID uid = event.getPlayer().getUniqueId();
        downedUntil.remove(uid);
        downedProgress.remove(uid);
    }

    @EventHandler
    public void onDownedMove(PlayerMoveEvent event) {
        if (!isDowned(event.getPlayer().getUniqueId())) return;
        if (event.getTo().getY() > event.getFrom().getY() + 0.1) {
            event.setTo(event.getFrom()); // Cannot jump while downed
        }
    }

    private boolean hasLivingSquadmateNearby(Player player) {
        Squad s = playerSquads.get(player.getUniqueId());
        if (s == null || s.members.size() < 2) return false;
        for (UUID memberId : s.members) {
            if (memberId.equals(player.getUniqueId())) continue;
            Player mate = Bukkit.getPlayer(memberId);
            if (mate != null && mate.isOnline() && !mate.isDead() && !isDowned(memberId)
                    && mate.getWorld().equals(player.getWorld())
                    && mate.getLocation().distanceSquared(player.getLocation()) <= 64.0 * 64.0) {
                return true;
            }
        }
        return false;
    }

    // ==================== CO-OP FIELD MEDICINE & REVIVE ====================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCoopHealOrRevive(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!(event.getRightClicked() instanceof Player target)) return;

        Player medic = event.getPlayer();
        if (isDowned(medic.getUniqueId())) return;

        ItemStack item = medic.getInventory().getItemInMainHand();
        PlayerSurvivalState targetState = stateManager.get(target);
        PlayerSurvivalState medicState = stateManager.get(medic);

        // 1. Reviving a Downed player
        if (isDowned(target.getUniqueId())) {
            event.setCancelled(true);
            boolean hasBandage = CustomItems.isCustomItem(item, "clean_bandage")
                    || CustomItems.isCustomItem(item, "dirty_bandage")
                    || CustomItems.isCustomItem(item, "herbal_poultice");
            if (hasBandage) {
                item.subtract(1);
                completeRevive(medic, target, true);
                return;
            }
            if (medic.isSneaking()) {
                int prog = downedProgress.getOrDefault(target.getUniqueId(), 0) + 1;
                downedProgress.put(target.getUniqueId(), prog);
                target.getWorld().playSound(target.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 1.0f);
                target.getWorld().spawnParticle(Particle.HEART, target.getLocation().add(0, 1.2, 0), 2, 0.2, 0.2, 0.2);
                if (prog >= 3) {
                    completeRevive(medic, target, false);
                } else {
                    medicState.pushToast(Component.text("Реанімація " + target.getName() + ": " + prog + "/3 (Shift+ПКМ)", NamedTextColor.YELLOW), 1500L);
                }
            } else {
                medicState.pushToast(Component.text("Для підняття: ПКМ пов'язкою або затисніть Shift+ПКМ (3 рази)!", NamedTextColor.RED), 2000L);
            }
            return;
        }

        // 2. Co-op Field Medicine on standing allies
        if (CustomItems.isCustomItem(item, "clean_bandage")) {
            if (!targetState.bleeding && target.getHealth() >= getMaxHp(target)) return;
            event.setCancelled(true);
            item.subtract(1);
            targetState.bleeding = false;
            targetState.bleedingSeverity = 0;
            targetState.bleedingTimer = 0;
            targetState.dirtyBandageTimer = 0;
            target.setHealth(Math.min(getMaxHp(target), target.getHealth() + 3.0));
            target.getWorld().playSound(target.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 1.2f);
            medicState.pushToast(Component.text("Ви перев'язали рани " + target.getName() + " (+1.5 серця).", NamedTextColor.GREEN), 2500L);
            targetState.pushToast(Component.text(medic.getName() + " перев'язав вашу рану чистою пов'язкою!", NamedTextColor.GREEN), 2500L);
            return;
        }

        if (CustomItems.isCustomItem(item, "splint") && targetState.fracture && targetState.splintRecoverySeconds == 0) {
            event.setCancelled(true);
            item.subtract(1);
            targetState.splintRecoverySeconds = Math.max(30, cfg.splintRecoverySeconds - 30);
            target.getWorld().playSound(target.getLocation(), Sound.BLOCK_WOOD_PLACE, 1.0f, 1.0f);
            medicState.pushToast(Component.text("Ви наклали шину " + target.getName() + " (прискорене зрощення!).", NamedTextColor.GREEN), 2500L);
            targetState.pushToast(Component.text(medic.getName() + " зафіксував вашу ногу шиною!", NamedTextColor.GREEN), 2500L);
            return;
        }

        if (CustomItems.isCustomItem(item, "herbal_poultice")) {
            event.setCancelled(true);
            item.subtract(1);
            targetState.pendingInfectionRisk = 0;
            targetState.dirtyBandageTimer = 0;
            if (targetState.plagueStage == 1) {
                targetState.plagueTimer = Math.max(0, targetState.plagueTimer - 60);
            }
            target.getWorld().playSound(target.getLocation(), Sound.ITEM_BONE_MEAL_USE, 1.0f, 0.9f);
            medicState.pushToast(Component.text("Ви обробили рани " + target.getName() + " березовим дьогтем.", NamedTextColor.GREEN), 2500L);
            targetState.pushToast(Component.text(medic.getName() + " знезаразив ваші рани травами!", NamedTextColor.GREEN), 2500L);
            return;
        }

        if (CustomItems.isCustomItem(item, "boiled_water") && medic.isSneaking()) {
            event.setCancelled(true);
            item.subtract(1);
            medic.getInventory().addItem(new ItemStack(Material.GLASS_BOTTLE));
            targetState.thirst = Math.min(100.0, targetState.thirst + cfg.boiledWaterRestore);
            target.getWorld().playSound(target.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 1.1f);
            medicState.pushToast(Component.text("Ви напоїли " + target.getName() + " чистою водою.", NamedTextColor.AQUA), 2200L);
            targetState.pushToast(Component.text(medic.getName() + " дав вам ковток чистої води!", NamedTextColor.AQUA), 2200L);
        }
    }

    private void completeRevive(Player medic, Player target, boolean usedMedicine) {
        UUID tId = target.getUniqueId();
        downedUntil.remove(tId);
        downedProgress.remove(tId);
        target.removePotionEffect(PotionEffectType.SLOWNESS);
        target.removePotionEffect(PotionEffectType.BLINDNESS);
        target.setHealth(Math.min(getMaxHp(target), usedMedicine ? 8.0 : 5.0));
        target.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 80, 1, false, false, true));

        PlayerSurvivalState ts = stateManager.get(target);
        if (usedMedicine) {
            ts.bleeding = false;
            ts.bleedingSeverity = 0;
        }

        target.getWorld().playSound(target.getLocation(), Sound.ITEM_TOTEM_USE, 0.6f, 1.3f);
        target.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, target.getLocation().add(0, 1.0, 0), 15, 0.4, 0.5, 0.4);
        stateManager.get(medic).pushToast(Component.text("Ви підняли на ноги " + target.getName() + "!", NamedTextColor.GREEN), 3000L);
        ts.pushToast(Component.text(medic.getName() + " врятував вам життя!", NamedTextColor.GREEN), 3000L);
    }

    // ==================== SQUAD TRACKER COMPASS ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onCompassInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.COMPASS) return;

        Player player = event.getPlayer();
        List<Player> mates = new ArrayList<>();
        for (Player m : getOnlineSquadmates(player)) {
            if (!m.equals(player) && m.getWorld().equals(player.getWorld())) {
                mates.add(m);
            }
        }

        if (mates.isEmpty()) {
            stateManager.get(player).pushToast(Component.text("Немає союзників загону у цьому світі (/squad).", NamedTextColor.YELLOW), 2400L);
            return;
        }

        UUID current = compassTarget.get(player.getUniqueId());
        int nextIdx = 0;
        for (int i = 0; i < mates.size(); i++) {
            if (mates.get(i).getUniqueId().equals(current)) {
                nextIdx = (i + 1) % mates.size();
                break;
            }
        }

        Player chosen = mates.get(nextIdx);
        compassTarget.put(player.getUniqueId(), chosen.getUniqueId());
        player.setCompassTarget(chosen.getLocation());
        int dist = (int) Math.round(player.getLocation().distance(chosen.getLocation()));
        PlayerSurvivalState cs = stateManager.get(chosen);
        String cond = isDowned(chosen.getUniqueId()) ? "ПРИ СМЕРТІ!"
                : (cs.bleeding ? "Кровить" : (cs.plagueStage > 0 ? "Заражений" : "Норма"));

        player.playSound(player.getLocation(), Sound.ITEM_LODESTONE_COMPASS_LOCK, 0.8f, 1.3f);
        stateManager.get(player).pushToast(
                Component.text("Пеленг: " + chosen.getName() + " (" + dist + "м | " + (int) chosen.getHealth() + " HP | " + cond + ")", NamedTextColor.AQUA),
                3000L
        );
    }

    // ==================== SQUAD CHAT (@prefix or /p) ====================

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSquadChatPrefix(AsyncChatEvent event) {
        String plain = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        if (!plain.startsWith("@") || plain.length() <= 1) return;

        Player player = event.getPlayer();
        Squad squad = getSquad(player.getUniqueId());
        if (squad == null) return;

        event.setCancelled(true);
        String msg = plain.substring(1).trim();
        Bukkit.getScheduler().runTask(plugin, () -> sendSquadMessage(player, squad, msg));
    }

    public void sendSquadMessage(Player sender, Squad squad, String msg) {
        Component formatted = Component.text("[Загін • " + squad.name + "] ", NamedTextColor.GREEN)
                .append(Component.text(sender.getName() + ": ", NamedTextColor.WHITE))
                .append(Component.text(msg, NamedTextColor.GRAY));
        broadcastToSquad(squad, formatted);
        if (sender.getWorld().getName().equals(cfg.worldName)) {
            noiseBus.emitNoise(sender, sender.getLocation(), 8.0);
        }
    }

    public void broadcastToSquad(Squad squad, Component message) {
        if (squad == null) return;
        for (UUID memberId : squad.members) {
            Player p = Bukkit.getPlayer(memberId);
            if (p != null && p.isOnline()) {
                p.sendMessage(message);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uid = event.getPlayer().getUniqueId();
        downedUntil.remove(uid);
        downedProgress.remove(uid);
    }

    // ==================== /squad & /p COMMANDS ====================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Команда доступна лише для гравців.");
            return true;
        }

        if (command.getName().equalsIgnoreCase("p")) {
            Squad squad = getSquad(player.getUniqueId());
            if (squad == null) {
                player.sendMessage(Component.text("Ви не перебуваєте у загоні. Створіть: /squad create <назва>", NamedTextColor.RED));
                return true;
            }
            if (args.length == 0) {
                player.sendMessage(Component.text("Використання: /p <повідомлення> (або @повідомлення в чаті)", NamedTextColor.YELLOW));
                return true;
            }
            sendSquadMessage(player, squad, String.join(" ", args));
            return true;
        }

        if (args.length == 0) {
            sendSquadHelp(player);
            return true;
        }

        String sub = args[0].toLowerCase();
        UUID uid = player.getUniqueId();

        switch (sub) {
            case "create" -> {
                if (playerSquads.containsKey(uid)) {
                    player.sendMessage(Component.text("Ви вже у загоні! Спочатку вийдіть: /squad leave", NamedTextColor.RED));
                    return true;
                }
                if (args.length < 2) {
                    player.sendMessage(Component.text("Вкажіть назву загону: /squad create <назва>", NamedTextColor.YELLOW));
                    return true;
                }
                String name = args[1].replaceAll("[^a-zA-Zа-яА-ЯіїєґІЇЄҐ0-9_-]", "");
                if (name.length() < 2 || name.length() > 14) {
                    player.sendMessage(Component.text("Назва загону має містити від 2 до 14 символів.", NamedTextColor.RED));
                    return true;
                }
                if (squadsByName.containsKey(name.toLowerCase())) {
                    player.sendMessage(Component.text("Загін із такою назвою вже існує!", NamedTextColor.RED));
                    return true;
                }
                Squad squad = new Squad(name, uid);
                squadsByName.put(name.toLowerCase(), squad);
                playerSquads.put(uid, squad);
                player.playSound(player.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_0, 0.7f, 1.2f);
                player.sendMessage(Component.text("[Загін] Створено загін вцілілих «" + name + "»! Запросіть друзів: /squad invite <нік>", NamedTextColor.GREEN));
            }
            case "invite" -> {
                Squad squad = getSquad(uid);
                if (squad == null || !squad.leader.equals(uid)) {
                    player.sendMessage(Component.text("Лише лідер загону може запрошувати гравців.", NamedTextColor.RED));
                    return true;
                }
                if (args.length < 2) {
                    player.sendMessage(Component.text("Використання: /squad invite <нік>", NamedTextColor.YELLOW));
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null || !target.isOnline()) {
                    player.sendMessage(Component.text("Гравця не знайдено онлайн.", NamedTextColor.RED));
                    return true;
                }
                if (playerSquads.containsKey(target.getUniqueId())) {
                    player.sendMessage(Component.text("Цей гравець уже в іншому загоні.", NamedTextColor.RED));
                    return true;
                }
                pendingInvites.put(target.getUniqueId(), squad.name.toLowerCase());
                player.sendMessage(Component.text("Запрошення надіслано гравцю " + target.getName() + ".", NamedTextColor.GREEN));
                target.sendMessage(Component.text("[Загін] ", NamedTextColor.GOLD)
                        .append(Component.text(player.getName() + " запрошує вас до загону «" + squad.name + "»! ", NamedTextColor.YELLOW))
                        .append(Component.text("Введіть /squad accept", NamedTextColor.GREEN)));
            }
            case "accept" -> {
                String sqKey = pendingInvites.remove(uid);
                if (sqKey == null) {
                    player.sendMessage(Component.text("У вас немає активних запрошень у загін.", NamedTextColor.RED));
                    return true;
                }
                Squad squad = squadsByName.get(sqKey);
                if (squad == null) {
                    player.sendMessage(Component.text("Цього загону більше не існує.", NamedTextColor.RED));
                    return true;
                }
                squad.members.add(uid);
                playerSquads.put(uid, squad);
                broadcastToSquad(squad, Component.text("[Загін] " + player.getName() + " приєднався до загону!", NamedTextColor.GREEN));
            }
            case "leave" -> {
                Squad squad = playerSquads.remove(uid);
                if (squad == null) {
                    player.sendMessage(Component.text("Ви не перебуваєте у загоні.", NamedTextColor.RED));
                    return true;
                }
                squad.members.remove(uid);
                player.sendMessage(Component.text("Ви покинули загін «" + squad.name + "».", NamedTextColor.YELLOW));
                if (squad.members.isEmpty()) {
                    squadsByName.remove(squad.name.toLowerCase());
                } else {
                    if (squad.leader.equals(uid)) {
                        squad.leader = squad.members.iterator().next();
                    }
                    broadcastToSquad(squad, Component.text("[Загін] " + player.getName() + " покинув загін.", NamedTextColor.YELLOW));
                }
            }
            case "kick" -> {
                Squad squad = getSquad(uid);
                if (squad == null || !squad.leader.equals(uid)) {
                    player.sendMessage(Component.text("Лише лідер загону може виключати учасників.", NamedTextColor.RED));
                    return true;
                }
                if (args.length < 2) {
                    player.sendMessage(Component.text("Використання: /squad kick <нік>", NamedTextColor.YELLOW));
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null || !squad.members.contains(target.getUniqueId()) || target.equals(player)) {
                    player.sendMessage(Component.text("Цього гравця немає у вашому загоні.", NamedTextColor.RED));
                    return true;
                }
                squad.members.remove(target.getUniqueId());
                playerSquads.remove(target.getUniqueId());
                target.sendMessage(Component.text("Вас виключено із загону «" + squad.name + "».", NamedTextColor.RED));
                broadcastToSquad(squad, Component.text("[Загін] " + target.getName() + " виключено із загону.", NamedTextColor.YELLOW));
            }
            case "info", "list" -> {
                Squad squad = getSquad(uid);
                if (squad == null) {
                    sendSquadHelp(player);
                    return true;
                }
                player.sendMessage(Component.text("--- Загін «" + squad.name + "» (" + squad.members.size() + " учасн.) ---", NamedTextColor.GOLD));
                for (UUID memberId : squad.members) {
                    Player m = Bukkit.getPlayer(memberId);
                    String roleTag = squad.leader.equals(memberId) ? " [Лідер]" : "";
                    if (m != null && m.isOnline()) {
                        int dist = m.getWorld().equals(player.getWorld()) ? (int) player.getLocation().distance(m.getLocation()) : -1;
                        String distStr = dist >= 0 ? (dist + "м") : m.getWorld().getName();
                        player.sendMessage(Component.text(" • " + m.getName() + roleTag + " — ", NamedTextColor.GREEN)
                                .append(Component.text((int) m.getHealth() + " HP | " + distStr, NamedTextColor.WHITE)));
                    } else {
                        player.sendMessage(Component.text(" • Офлайн учасник" + roleTag, NamedTextColor.GRAY));
                    }
                }
            }
            default -> sendSquadHelp(player);
        }
        return true;
    }

    private void sendSquadHelp(Player player) {
        player.sendMessage(Component.text("--- Кооперативний Загін Вцілілих (/squad) ---", NamedTextColor.GOLD));
        player.sendMessage(Component.text("/squad create <назва> ", NamedTextColor.YELLOW).append(Component.text("— створити загін", NamedTextColor.GRAY)));
        player.sendMessage(Component.text("/squad invite <нік> ", NamedTextColor.YELLOW).append(Component.text("— запросити друга", NamedTextColor.GRAY)));
        player.sendMessage(Component.text("/squad accept / leave ", NamedTextColor.YELLOW).append(Component.text("— прийняти / вийти", NamedTextColor.GRAY)));
        player.sendMessage(Component.text("/squad info ", NamedTextColor.YELLOW).append(Component.text("— стан і дистанція до своїх", NamedTextColor.GRAY)));
        player.sendMessage(Component.text("/p <текст> або @текст ", NamedTextColor.YELLOW).append(Component.text("— чат загону", NamedTextColor.GRAY)));
        player.sendMessage(Component.text("Бонуси загону: ", NamedTextColor.GREEN)
                .append(Component.text("спільне РТП зі спавну, спільні барикади/двері, відсутність своїх ударів, реанімація при смерті, пеленг компасом і лікування ПКМ по другу!", NamedTextColor.WHITE)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("p")) return Collections.emptyList();
        if (args.length == 1) {
            return List.of("create", "invite", "accept", "leave", "kick", "info");
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("invite") || args[0].equalsIgnoreCase("kick"))) {
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
            return names;
        }
        return Collections.emptyList();
    }

    private static Player extractAttacker(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        return null;
    }

    private static double getMaxHp(Player p) {
        var attr = p.getAttribute(Attribute.MAX_HEALTH);
        return attr != null ? attr.getValue() : 20.0;
    }
}
