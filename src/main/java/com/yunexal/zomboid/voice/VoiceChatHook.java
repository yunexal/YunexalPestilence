package com.yunexal.zomboid.voice;

import com.yunexal.zomboid.Zomboid;
import com.yunexal.zomboid.acoustics.NoiseBus;
import com.yunexal.zomboid.config.ZomboidConfig;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.packets.MicrophonePacket;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class VoiceChatHook implements VoicechatPlugin {

    private static VoiceChatHook instance;
    private final ZomboidConfig cfg;
    private final NoiseBus noiseBus;
    private volatile VoicechatServerApi serverApi;
    private final Map<UUID, Long> lastSoundAlert = new ConcurrentHashMap<>();

    public VoiceChatHook(ZomboidConfig cfg, NoiseBus noiseBus) {
        instance = this;
        this.cfg = cfg;
        this.noiseBus = noiseBus;
    }

    public static VoiceChatHook getInstance() {
        return instance;
    }

    public VoicechatServerApi getServerApi() {
        return serverApi;
    }

    public boolean isVoiceActive(Player player) {
        if (serverApi == null || player == null) return false;
        VoicechatConnection conn = serverApi.getConnectionOf(player.getUniqueId());
        return conn != null && conn.isInstalled() && conn.isConnected() && !conn.isDisabled();
    }

    @Override
    public String getPluginId() {
        return "zomboid_voice";
    }

    @Override
    public void initialize(VoicechatApi api) {
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, this::onServerStarted);
        registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophonePacket);
    }

    private void onServerStarted(VoicechatServerStartedEvent event) {
        this.serverApi = event.getVoicechat();
        Zomboid.getInstance().getLogger().info("Simple Voice Chat інтегровано у Zomboid AI.");
    }

    private void onMicrophonePacket(MicrophonePacketEvent event) {
        VoicechatConnection connection = event.getSenderConnection();
        if (connection == null) return;

        Object playerObj = connection.getPlayer().getPlayer();
        if (!(playerObj instanceof Player player)) return;

        long now = System.currentTimeMillis();
        Long lastAlert = lastSoundAlert.get(player.getUniqueId());
        if (lastAlert != null && now - lastAlert < 550L) {
            return;
        }
        lastSoundAlert.put(player.getUniqueId(), now);

        MicrophonePacket packet = event.getPacket();
        byte[] opusData = packet.getOpusEncodedData();
        double radius;
        if (packet.isWhispering()) {
            radius = cfg.voiceWhisperNoise;
        } else if (opusData != null && opusData.length > 200) {
            radius = cfg.voiceShoutNoise;
        } else {
            radius = cfg.voiceNormalNoise;
        }

        noiseBus.emitNoise(player, player.getLocation(), radius);
    }
}
