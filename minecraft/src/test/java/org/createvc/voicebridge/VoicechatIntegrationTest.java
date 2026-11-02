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

    @Test
    void canceledCreationDoesNotCreatePhantomMembership() {
        dispatch(CreateGroupEvent.class, event(CreateGroupEvent.class, group()));
        // A later listener cancels the event; the actual connection stays groupless.
        drain();
        assertTrue(VoicechatIntegration.snapshot().isEmpty());
        assertTrue(VoicechatIntegration.groupSnapshot().isEmpty());
        assertEquals(0, changes.get());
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
