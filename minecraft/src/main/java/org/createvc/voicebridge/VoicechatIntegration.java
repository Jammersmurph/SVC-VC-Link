package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.JoinGroupEvent;
import de.maxhenkel.voicechat.api.events.LeaveGroupEvent;
import de.maxhenkel.voicechat.api.events.PlayerDisconnectedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side Simple Voice Chat group observation.
 * Never exposes passwords or bridges audio before authorization is implemented.
 */
@ForgeVoicechatPlugin
public final class VoicechatIntegration implements VoicechatPlugin {
    private static final Map<UUID, UUID> PLAYER_GROUPS = new ConcurrentHashMap<>();

    @Override
    public String getPluginId() {
        return SvcDvcLink.MOD_ID;
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(JoinGroupEvent.class, event -> {
            if (event.getConnection() == null || event.getGroup() == null) return;
            UUID player = event.getConnection().getPlayer().getUuid();
            PLAYER_GROUPS.put(player, event.getGroup().getId());
        });
        registration.registerEvent(LeaveGroupEvent.class, event -> {
            if (event.getConnection() == null) return;
            PLAYER_GROUPS.remove(event.getConnection().getPlayer().getUuid());
        });
        registration.registerEvent(PlayerDisconnectedEvent.class, event -> {
            if (event.getConnection() != null) {
                PLAYER_GROUPS.remove(event.getConnection().getPlayer().getUuid());
            }
        });
        registration.registerEvent(VoicechatServerStoppedEvent.class, event -> PLAYER_GROUPS.clear());
    }

    public static Map<UUID, UUID> snapshot() {
        return Map.copyOf(PLAYER_GROUPS);
    }
}
