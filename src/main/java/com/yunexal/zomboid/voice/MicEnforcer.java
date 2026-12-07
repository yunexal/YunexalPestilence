package com.yunexal.zomboid.voice;

import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import com.yunexal.zomboid.state.PlayerSurvivalState;
import com.yunexal.zomboid.state.StateManager;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class MicEnforcer extends BukkitRunnable implements Listener {

    private final ZomboidConfig cfg;
    private final NoiseBus noiseBus;
    private final StateManager stateManager;
    private final Map<UUID, Integer> graceSeconds = new ConcurrentHashMap<>();

    public MicEnforcer(ZomboidConfig cfg, NoiseBus noiseBus, StateManager stateManager) {
        this.cfg = cfg;
        this.noiseBus = noiseBus;
        this.stateManager = stateManager;
    }

    @Override
    public void run() {
        if (!cfg.strictVoiceRequired) return;

        VoiceChatHook hook = VoiceChatHook.getInstance();
        VoicechatServerApi api = hook != null ? hook.getServerApi() : null;
        if (api == null) return;

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission("zomboid.admin") || player.isOp()) continue;

            if (!hook.isVoiceActive(player)) {
                int count = graceSeconds.getOrDefault(player.getUniqueId(), 0) + 2;
                graceSeconds.put(player.getUniqueId(), count);
                PlayerSurvivalState st = stateManager.get(player);

                if (count >= 10) {
                    st.pushToast(Component.text("Голосовий зв'язок вимкнено! У Zomboid голос обов'язковий.", NamedTextColor.RED), 2500L);
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 255, false, false, false));
                    player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0, false, false, false));
                } else {
                    st.pushToast(Component.text("Увімкніть Simple Voice Chat (" + (10 - count) + "с)", NamedTextColor.YELLOW), 2000L);
                }
            } else {
                graceSeconds.remove(player.getUniqueId());
            }
        }
    }

    @EventHandler
    public void onJoinInfo(PlayerJoinEvent event) {
        if (cfg.strictVoiceRequired) return;
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("Zomboid"), () -> {
            if (!player.isOnline()) return;
            VoiceChatHook hook = VoiceChatHook.getInstance();
            if (hook == null || !hook.isVoiceActive(player)) {
                player.sendMessage(Component.text("[Zomboid] ", NamedTextColor.GOLD)
                        .append(Component.text("Simple Voice Chat не підключено. Ви можете грати вільно: ", NamedTextColor.GRAY))
                        .append(Component.text("звичайний чат чутно поруч (22 бл) і він приваблює зомбі. Для шепоту — /w або Shift.", NamedTextColor.YELLOW)));
            }
        }, 60L);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onProximityChat(AsyncChatEvent event) {
        Player sender = event.getPlayer();
        String plain = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        if (plain.isEmpty()) return;

        event.setCancelled(true);

        final double hearRadius;
        final double noiseRadius;
        final String modeLabel;
        final NamedTextColor tagColor;
        final String cleanText;

        if (plain.startsWith("!")) {
            hearRadius = cfg.textShoutRadius;
            noiseRadius = cfg.voiceShoutNoise;
            modeLabel = "[Крик] ";
            tagColor = NamedTextColor.RED;
            cleanText = plain.substring(1).trim();
        } else if (sender.isSneaking()) {
            hearRadius = cfg.textWhisperRadius;
            noiseRadius = cfg.voiceWhisperNoise;
            modeLabel = "[Шепіт] ";
            tagColor = NamedTextColor.DARK_GRAY;
            cleanText = plain;
        } else {
            hearRadius = cfg.textChatRadius;
            noiseRadius = cfg.voiceNormalNoise;
            modeLabel = "";
            tagColor = NamedTextColor.GRAY;
            cleanText = plain;
        }

        if (cleanText.isEmpty()) return;

        Component formatted = Component.text(modeLabel, tagColor)
                .append(Component.text(sender.getName(), NamedTextColor.WHITE))
                .append(Component.text(": ", NamedTextColor.DARK_GRAY))
                .append(Component.text(cleanText, NamedTextColor.GRAY));

        org.bukkit.plugin.Plugin plugin = Bukkit.getPluginManager().getPlugin("Zomboid");
        if (plugin != null && plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (Player p : sender.getWorld().getPlayers()) {
                    if (p.getLocation().distanceSquared(sender.getLocation()) <= hearRadius * hearRadius) {
                        p.sendMessage(formatted);
                    }
                }
                noiseBus.emitNoise(sender, sender.getLocation(), noiseRadius);
            });
        }
    }

    public void sendWhisper(Player sender, String text) {
        double r = cfg.textWhisperRadius;
        Component msg = Component.text("[Шепіт] ", NamedTextColor.DARK_GRAY)
                .append(Component.text(sender.getName(), NamedTextColor.GRAY))
                .append(Component.text(": " + text, NamedTextColor.DARK_GRAY));
        for (Player p : sender.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(sender.getLocation()) <= r * r) {
                p.sendMessage(msg);
            }
        }
        noiseBus.emitNoise(sender, sender.getLocation(), cfg.voiceWhisperNoise);
    }

    public void sendShout(Player sender, String text) {
        double r = cfg.textShoutRadius;
        Component msg = Component.text("[Крик] ", NamedTextColor.RED)
                .append(Component.text(sender.getName(), NamedTextColor.GOLD))
                .append(Component.text(": " + text, NamedTextColor.WHITE));
        for (Player p : sender.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(sender.getLocation()) <= r * r) {
                p.sendMessage(msg);
            }
        }
        noiseBus.emitNoise(sender, sender.getLocation(), cfg.voiceShoutNoise);
    }
}
