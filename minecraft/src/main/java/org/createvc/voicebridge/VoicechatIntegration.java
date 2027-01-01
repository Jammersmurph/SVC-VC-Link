package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.CreateGroupEvent;
import de.maxhenkel.voicechat.api.events.GroupEvent;
import de.maxhenkel.voicechat.api.events.RemoveGroupEvent;
import de.maxhenkel.voicechat.api.events.JoinGroupEvent;
import de.maxhenkel.voicechat.api.events.LeaveGroupEvent;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.PlayerDisconnectedEvent;
import de.maxhenkel.voicechat.api.events.PlayerConnectedEvent;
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
                            String type, String personalUser) {
        public GroupInfo(UUID id, String name, boolean passwordProtected, boolean hidden, boolean persistent, String type) {
            this(id, name, passwordProtected, hidden, persistent, type, null);
        }
    }

    private static final Map<UUID, UUID> PLAYER_GROUPS = new ConcurrentHashMap<>();
    private static final Map<UUID, GroupInfo> GROUPS = new ConcurrentHashMap<>();
    private static volatile Runnable membershipChangeListener = () -> {};
    private static volatile Consumer<MicrophonePacketEvent> microphonePacketListener = event -> {};
    private static volatile Consumer<VoicechatServerApi> serverApiListener = api -> {};
    private static volatile Consumer<Runnable> groupEventScheduler = Runnable::run;
    private static volatile java.util.function.Predicate<UUID> groupRetention = id -> false;
    private static final java.util.Set<UUID> DISCORD_HELD_GROUPS = ConcurrentHashMap.newKeySet();
    private static volatile VoicechatServerApi activeApi;
    private static volatile Consumer<UUID> playerConnectionListener = ignored -> {};

    public static void setPlayerConnectionListener(Consumer<UUID> listener) {
        playerConnectionListener = listener == null ? ignored -> {} : listener;
    }
    private static volatile java.util.function.Function<Group, Boolean> persistenceAdapter = SvcGroupPersistence::promote;

    static void setPersistenceAdapter(java.util.function.Function<Group, Boolean> adapter) {
        persistenceAdapter = adapter == null ? SvcGroupPersistence::promote : adapter;
    }

    public static void setGroupRetention(java.util.function.Predicate<UUID> retention) {
        groupRetention = retention == null ? id -> false : retention;
    }

    /** Called on human Discord voice-state changes; all SVC mutations stay on its server thread. */
    public static void cleanupRetainedGroups() {
        VoicechatServerApi api = activeApi;
        if (api == null) return;
        groupEventScheduler.accept(() -> {
            if (activeApi != api) return;
            for (UUID id : java.util.Set.copyOf(DISCORD_HELD_GROUPS)) {
                if (PLAYER_GROUPS.containsValue(id) || groupRetention.test(id)) continue;
                Group group = api.getGroup(id);
                if (group == null) {
                    DISCORD_HELD_GROUPS.remove(id);
                    GROUPS.remove(id);
                } else {
                    api.removeGroup(id); // Removal remains cancellable by other plugins.
                }
            }
        });
    }

    /** Queue group reads until after SVC commits its cancellable pre-change events. */
    public static void setGroupEventScheduler(Consumer<Runnable> scheduler) {
        groupEventScheduler = scheduler;
    }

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
            System.err.println("[SVC-VC Link] Membership-change callback failed.");
        }
    }

    @Override
    public String getPluginId() { return SvcVcLink.MOD_ID; }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, event -> {
            activeApi = event.getVoicechat();
            try { serverApiListener.accept(event.getVoicechat()); }
            catch (RuntimeException exception) {
                System.err.println("[SVC-VC Link] Unable to initialize the Discord audio bridge.");
            }
        });
        registration.registerEvent(MicrophonePacketEvent.class, event -> {
            try { microphonePacketListener.accept(event); }
            catch (RuntimeException exception) {
                System.err.println("[SVC-VC Link] Microphone forwarding callback failed.");
            }
        });
        // Creating a group automatically joins its creator but does NOT emit JoinGroupEvent.
        registration.registerEvent(CreateGroupEvent.class, VoicechatIntegration::scheduleGroupRefresh);
        registration.registerEvent(JoinGroupEvent.class, VoicechatIntegration::scheduleGroupRefresh);
        registration.registerEvent(LeaveGroupEvent.class, VoicechatIntegration::scheduleGroupRefresh);
        registration.registerEvent(RemoveGroupEvent.class, event -> {
            Group group = event.getGroup();
            if (group == null) return;
            UUID id = group.getId();
            if (groupRetention.test(id)) {
                boolean managed = DISCORD_HELD_GROUPS.contains(id);
                if (!group.isPersistent() && persistenceAdapter.apply(group)) {
                    DISCORD_HELD_GROUPS.add(id);
                    managed = true;
                }
                // SVC only permits cancellation after the group is persistent.
                // Do not take ownership of groups another plugin made persistent.
                if (managed && event.cancel()) {
                    GROUPS.put(id, describe(group));
                    return;
                }
            }
            groupEventScheduler.accept(() -> {
                if (event.getVoicechat().getGroup(id) == null) {
                    DISCORD_HELD_GROUPS.remove(id);
                    if (GROUPS.remove(id) != null) notifyMembershipChanged();
                }
            });
        });
        registration.registerEvent(PlayerDisconnectedEvent.class, event -> {
            UUID oldGroup = PLAYER_GROUPS.remove(event.getPlayerUuid());
            if (oldGroup != null && PLAYER_GROUPS.values().stream().noneMatch(oldGroup::equals) && !groupRetention.test(oldGroup)) {
                forgetTemporary(oldGroup);
            }
            notifyMembershipChanged();
        });
        registration.registerEvent(PlayerConnectedEvent.class, event -> {
            if (event.getConnection() != null && event.getConnection().getPlayer() != null) {
                playerConnectionListener.accept(event.getConnection().getPlayer().getUuid());
            }
        });
        registration.registerEvent(VoicechatServerStoppedEvent.class, event -> {
            PLAYER_GROUPS.clear();
            GROUPS.clear();
            DISCORD_HELD_GROUPS.clear();
            activeApi = null;
            serverApiListener.accept(null);
            notifyMembershipChanged();
        });
    }

    private static void scheduleGroupRefresh(GroupEvent event) {
        if (event.getConnection() == null || event.getConnection().getPlayer() == null) return;
        UUID playerId = event.getConnection().getPlayer().getUuid();
        VoicechatServerApi api = event.getVoicechat();
        groupEventScheduler.accept(() -> {
            // Event payloads describe a proposed change; read the committed connection
            // instead so a later plugin cancellation cannot create phantom membership.
            var connection = api.getConnectionOf(playerId);
            Group group = connection == null ? null : connection.getGroup();
            UUID oldGroup = group == null ? PLAYER_GROUPS.remove(playerId) : PLAYER_GROUPS.put(playerId, group.getId());
            GroupInfo description = group == null ? null : describe(group);
            GroupInfo previous = group == null ? null : GROUPS.put(group.getId(), description);
            if (oldGroup != null && PLAYER_GROUPS.values().stream().noneMatch(oldGroup::equals)
                    && !groupRetention.test(oldGroup)) forgetTemporary(oldGroup);
            UUID currentGroup = group == null ? null : group.getId();
            if (!java.util.Objects.equals(oldGroup, currentGroup)
                    || !java.util.Objects.equals(previous, description)) notifyMembershipChanged();
        });
    }

    private static void forgetTemporary(UUID id) {
        GROUPS.computeIfPresent(id, (key, group) -> group.persistent() ? group : null);
    }

    static GroupInfo describe(Group group) {
        boolean hidden;
        try { hidden = group.isHidden(); }
        catch (NoSuchMethodError beforeHiddenGroups) { hidden = false; }
        return new GroupInfo(group.getId(), group.getName(), group.hasPassword(), hidden,
                group.isPersistent(), String.valueOf(group.getType()));
    }

    public static Map<UUID, UUID> snapshot() { return Map.copyOf(PLAYER_GROUPS); }
    public static Map<UUID, GroupInfo> groupSnapshot() { return Map.copyOf(GROUPS); }
}
