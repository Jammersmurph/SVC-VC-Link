package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.ServerPlayer;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class VoicechatIntegrationTest {
    private final Map<Class<?>, Consumer<?>> handlers = new HashMap<>();
    private final Queue<Runnable> pending = new ArrayDeque<>();
    private final UUID playerId = UUID.randomUUID();
    private final AtomicReference<Group> actualGroup = new AtomicReference<>();
    private final AtomicInteger changes = new AtomicInteger();
    private VoicechatConnection connection;
    private VoicechatServerApi api;

    @BeforeEach
    void setup() {
        new VoicechatIntegration().registerEvents(new EventRegistration() {
            @Override public <T extends Event> void registerEvent(Class<T> type, Consumer<T> handler, int priority) {
                handlers.put(type, handler);
            }
        });
        VoicechatIntegration.setServerApiListener(ignored -> {});
        VoicechatIntegration.setGroupRetention(null);
        VoicechatIntegration.setPersistenceAdapter(null);
        dispatch(VoicechatServerStoppedEvent.class, proxy(VoicechatServerStoppedEvent.class, Map.of()));
        VoicechatIntegration.setMembershipChangeListener(changes::incrementAndGet);
        VoicechatIntegration.setGroupEventScheduler(pending::add);
        ServerPlayer player = proxy(ServerPlayer.class, Map.of("getUuid", () -> playerId));
        connection = proxy(VoicechatConnection.class, Map.of("getPlayer", () -> player, "getGroup", actualGroup::get));
        api = proxy(VoicechatServerApi.class, Map.of("getConnectionOf", () -> connection));
    }

    @AfterEach
    void cleanup() {
        VoicechatIntegration.setMembershipChangeListener(null);
        VoicechatIntegration.setGroupRetention(null);
        VoicechatIntegration.setPersistenceAdapter(null);
        VoicechatIntegration.setGroupEventScheduler(Runnable::run);
        dispatch(VoicechatServerStoppedEvent.class, proxy(VoicechatServerStoppedEvent.class, Map.of()));
    }

    @Test
    void creationTracksCreatorWithoutAJoinEventAfterStateIsCommitted() {
        Group group = group();
        dispatch(CreateGroupEvent.class, event(CreateGroupEvent.class, group));
        assertTrue(VoicechatIntegration.snapshot().isEmpty());
        actualGroup.set(group); // SVC commits creation only after event handlers return.
        drain();
        assertEquals(Map.of(playerId, group.getId()), VoicechatIntegration.snapshot());
        assertEquals(group.getId(), VoicechatIntegration.groupSnapshot().get(group.getId()).id());
        assertEquals(1, changes.get());
    }

    @Test void emptyPersistentGroupRemainsUntilSvcConfirmsRemoval() {
        UUID id = UUID.randomUUID();
        var persistent = proxy(Group.class, Map.of("getId", () -> id, "getName", () -> "Crew",
                "hasPassword", () -> false, "isHidden", () -> false, "isPersistent", () -> true,
                "getType", () -> Group.Type.ISOLATED));
        actualGroup.set(persistent);
        dispatch(CreateGroupEvent.class, event(CreateGroupEvent.class, persistent));
        drain();
        actualGroup.set(null);
        dispatch(LeaveGroupEvent.class, event(LeaveGroupEvent.class, persistent));
        drain();
        assertTrue(VoicechatIntegration.snapshot().isEmpty());
        assertTrue(VoicechatIntegration.groupSnapshot().get(id).persistent());
        api = proxy(VoicechatServerApi.class, Map.of("getGroup", () -> null));
        dispatch(RemoveGroupEvent.class, event(RemoveGroupEvent.class, persistent));
        drain();
        assertFalse(VoicechatIntegration.groupSnapshot().containsKey(id));
    }

    @Test
    void canceledCreationDoesNotCreatePhantomMembership() {
        dispatch(CreateGroupEvent.class, event(CreateGroupEvent.class, group()));
        // A later listener cancels the event; the actual connection stays groupless.
        drain();
        assertTrue(VoicechatIntegration.snapshot().isEmpty());
        assertTrue(VoicechatIntegration.groupSnapshot().isEmpty());
        assertEquals(0, changes.get());
    }

    @Test void tracksOnlyPasswordPresenceAndNotifiesOnProtectionChangesWithoutReadingThePassword() {
        UUID id = UUID.randomUUID();
        var protectedGroup = new java.util.concurrent.atomic.AtomicBoolean(true);
        Group group = proxy(Group.class, Map.of("getId", () -> id, "getName", () -> "Private group",
                "hasPassword", protectedGroup::get, "isHidden", () -> false, "isPersistent", () -> false,
                "getType", () -> Group.Type.NORMAL));
        actualGroup.set(group);
        dispatch(CreateGroupEvent.class, event(CreateGroupEvent.class, group));
        drain();
        assertTrue(VoicechatIntegration.groupSnapshot().get(id).passwordProtected());
        protectedGroup.set(false);
        dispatch(JoinGroupEvent.class, event(JoinGroupEvent.class, group));
        drain();
        assertFalse(VoicechatIntegration.groupSnapshot().get(id).passwordProtected());
        assertEquals(2, changes.get());
    }

    @Test
    void joinsSwitchesAndLeavesFollowCommittedStateAndRemoveEmptyGroups() {
        Group first = group();
        actualGroup.set(first);
        dispatch(JoinGroupEvent.class, event(JoinGroupEvent.class, first));
        drain();
        Group second = group();
        dispatch(CreateGroupEvent.class, event(CreateGroupEvent.class, second));
        actualGroup.set(second);
        drain();
        assertFalse(VoicechatIntegration.groupSnapshot().containsKey(first.getId()));
        assertEquals(second.getId(), VoicechatIntegration.snapshot().get(playerId));
        dispatch(LeaveGroupEvent.class, event(LeaveGroupEvent.class, second));
        actualGroup.set(null);
        drain();
        assertTrue(VoicechatIntegration.snapshot().isEmpty());
        assertTrue(VoicechatIntegration.groupSnapshot().isEmpty());
        assertEquals(3, changes.get());
    }

    @Test
    void discordHumansRetainEmptySvcGroupUntilTheLastHumanLeaves() {
        var persistent = new java.util.concurrent.atomic.AtomicBoolean();
        UUID groupId = UUID.randomUUID();
        Group group = proxy(Group.class, Map.of("getId", () -> groupId, "getName", () -> "Retained group",
                "hasPassword", () -> false, "isHidden", () -> false, "isPersistent", persistent::get,
                "getType", () -> Group.Type.NORMAL));
        VoicechatIntegration.setPersistenceAdapter(candidate -> { persistent.set(true); return true; });
        var registeredGroup = new AtomicReference<>(group);
        var humansPresent = new java.util.concurrent.atomic.AtomicBoolean(true);
        var canceled = new java.util.concurrent.atomic.AtomicBoolean();
        VoicechatIntegration.setGroupRetention(id -> humansPresent.get());
        api = proxy(VoicechatServerApi.class, Map.of(
                "getConnectionOf", () -> connection,
                "getGroup", registeredGroup::get,
                "removeGroup", () -> {
                    dispatch(RemoveGroupEvent.class, proxy(RemoveGroupEvent.class, Map.of(
                            "getGroup", () -> group, "getVoicechat", () -> api)));
                    registeredGroup.set(null);
                    return true;
                }));
        dispatch(VoicechatServerStartedEvent.class, proxy(VoicechatServerStartedEvent.class, Map.of("getVoicechat", () -> api)));
        dispatch(CreateGroupEvent.class, event(CreateGroupEvent.class, group));
        actualGroup.set(group);
        drain();
        dispatch(LeaveGroupEvent.class, event(LeaveGroupEvent.class, group));
        actualGroup.set(null);
        dispatch(RemoveGroupEvent.class, proxy(RemoveGroupEvent.class, Map.of(
                "getGroup", () -> group,
                "cancel", () -> { canceled.set(persistent.get()); return persistent.get(); })));
        drain();
        assertTrue(canceled.get());
        assertTrue(persistent.get());
        assertTrue(VoicechatIntegration.snapshot().isEmpty());
        assertTrue(VoicechatIntegration.groupSnapshot().containsKey(group.getId()));
        VoicechatIntegration.cleanupRetainedGroups();
        drain();
        assertNotNull(registeredGroup.get());
        humansPresent.set(false);
        VoicechatIntegration.cleanupRetainedGroups();
        drain();
        assertNull(registeredGroup.get());
        assertFalse(VoicechatIntegration.groupSnapshot().containsKey(group.getId()));
    }

    private void drain() { while (!pending.isEmpty()) pending.remove().run(); }

    private <T extends GroupEvent> T event(Class<T> type, Group proposed) {
        return proxy(type, Map.of("getConnection", () -> connection, "getVoicechat", () -> api, "getGroup", () -> proposed));
    }

    private static Group group() {
        UUID id = UUID.randomUUID();
        return proxy(Group.class, Map.of("getId", () -> id, "getName", () -> "Test group", "hasPassword", () -> false,
                "isHidden", () -> false, "isPersistent", () -> false, "getType", () -> Group.Type.NORMAL));
    }

    @SuppressWarnings("unchecked")
    private <T extends Event> void dispatch(Class<T> type, T event) { ((Consumer<T>) handlers.get(type)).accept(event); }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Map<String, java.util.function.Supplier<?>> methods) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (object, method, args) -> {
            var supplier = methods.get(method.getName());
            if (supplier == null) throw new AssertionError("Unexpected method: " + method.getName());
            return supplier.get();
        });
    }
}
