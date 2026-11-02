package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.JoinGroupEvent;
import de.maxhenkel.voicechat.api.events.LeaveGroupEvent;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.PlayerDisconnectedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Server-side SVC group observation. Never stores group passwords. */
@ForgeVoicechatPlugin
public final class VoicechatIntegration implements VoicechatPlugin {
    public record GroupInfo(UUID id, String name, boolean passwordProtected, boolean hidden, boolean persistent,
                            String type) {}

    private static final Map<UUID, UUID> PLAYER_GROUPS = new ConcurrentHashMap<>();
    private static final Map<UUID, GroupInfo> GROUPS = new ConcurrentHashMap<>();
    private static volatile Runnable membershipChangeListener = () -> {};
    private static volatile Consumer<MicrophonePacketEvent> microphonePacketListener = event -> {};
    private static volatile Consumer<VoicechatServerApi> serverApiListener = api -> {};

    /** Register the bridge reconciliation callback; callbacks must remain non-blocking. */
    public static void setMembershipChangeListener(Runnable listener) {
        membershipChangeListener = listener == null ? () -> {} : listener;
    }

    public static void setMicrophonePacketListener(Consumer<MicrophonePacketEvent> listener) {
        microphonePacketListener = listener == null ? event -> {} : listener;
    }

    public static void setServerApiListener(Consumer<VoicechatServerApi> listener) {
        serverApiListener = listener == null ? api -> {} : listener;
    }

    private static void notifyMembershipChanged() {
        try { membershipChangeListener.run(); }
        catch (RuntimeException exception) {
            System.err.println("[SVC-DVC-Link] Membership-change callback failed.");
        }
    }

    @Override
    public String getPluginId() { return SvcDvcLink.MOD_ID; }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, event -> {
            try { serverApiListener.accept(event.getVoicechat()); }
            catch (RuntimeException exception) {
                System.err.println("[SVC-DVC-Link] Unable to initialize the Discord audio bridge.");
            }
        });
        registration.registerEvent(MicrophonePacketEvent.class, event -> {
            try { microphonePacketListener.accept(event); }
            catch (RuntimeException exception) {
                System.err.println("[SVC-DVC-Link] Microphone forwarding callback failed.");
            }
        });
        registration.registerEvent(JoinGroupEvent.class, event -> {
            if (event.getConnection() == null || event.getGroup() == null) return;
            UUID player = event.getConnection().getPlayer().getUuid();
            Group group = event.getGroup();
            PLAYER_GROUPS.put(player, group.getId());
            GROUPS.put(group.getId(), describe(group));
            notifyMembershipChanged();
        });
        registration.registerEvent(LeaveGroupEvent.class, event -> {
            if (event.getConnection() == null) return;
            UUID playerId = event.getConnection().getPlayer().getUuid();
            UUID oldGroup = PLAYER_GROUPS.remove(playerId);
            if (oldGroup != null && PLAYER_GROUPS.values().stream().noneMatch(oldGroup::equals)) {
                GROUPS.remove(oldGroup);
            }
            notifyMembershipChanged();
        });
        registration.registerEvent(PlayerDisconnectedEvent.class, event -> {
            UUID oldGroup = PLAYER_GROUPS.remove(event.getPlayerUuid());
            if (oldGroup != null && PLAYER_GROUPS.values().stream().noneMatch(oldGroup::equals)) {
                GROUPS.remove(oldGroup);
            }
            notifyMembershipChanged();
        });
        registration.registerEvent(VoicechatServerStoppedEvent.class, event -> {
            PLAYER_GROUPS.clear();
            GROUPS.clear();
            serverApiListener.accept(null);
            notifyMembershipChanged();
        });
    }

    private static GroupInfo describe(Group group) {
        return new GroupInfo(group.getId(), group.getName(), group.hasPassword(), group.isHidden(),
                group.isPersistent(), String.valueOf(group.getType()));
    }

    public static Map<UUID, UUID> snapshot() { return Map.copyOf(PLAYER_GROUPS); }
    public static Map<UUID, GroupInfo> groupSnapshot() { return Map.copyOf(GROUPS); }
}
