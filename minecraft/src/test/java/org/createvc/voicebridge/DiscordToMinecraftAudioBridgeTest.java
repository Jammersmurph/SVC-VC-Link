package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class DiscordToMinecraftAudioBridgeTest {
    @Test
    void targetRefreshKeepsEncoderOpenAndAudioFlowingUntilGroupIsRemoved() {
        var encoder = new Encoder();
        Set<VoicechatConnection> targets = new HashSet<>();
        AtomicInteger packets = new AtomicInteger();
        VoicechatConnection connection = proxy(VoicechatConnection.class, Map.of("isConnected", args -> true));
        StaticAudioChannel channel = proxy(StaticAudioChannel.class, Map.of(
                "setBypassGroupIsolation", args -> null,
                "clearTargets", args -> { targets.clear(); return null; },
                "addTarget", args -> { targets.add((VoicechatConnection) args[0]); return null; },
                "isClosed", args -> false,
                "flush", args -> null,
                "send", args -> { packets.incrementAndGet(); return null; }));
        VoicechatServerApi api = proxy(VoicechatServerApi.class, Map.of(
                "createStaticAudioChannel", args -> channel, "createEncoder", args -> encoder,
                "getConnectionOf", args -> connection));
        try (var bridge = new DiscordToMinecraftAudioBridge()) {
            bridge.setApi(api);
            UUID player = UUID.randomUUID(), group = UUID.randomUUID();
            bridge.updateTargets(Map.of(player, group));
            bridge.updateParticipants(Map.of(group, List.of(new DiscordPresenceTracker.Participant("111111111111111111", "Alice"))));
            bridge.acceptPcm(group, "111111111111111111", speech());
            bridge.updateTargets(Map.of(player, group));
            bridge.acceptPcm(group, "111111111111111111", speech());
            assertEquals(0, encoder.closed);
            assertEquals(2, encoder.encoded);
            assertEquals(2, packets.get());
            assertEquals(1, targets.size());
            bridge.updateTargets(Map.of());
            assertEquals(1, encoder.closed);
            assertTrue(targets.isEmpty());
            bridge.acceptPcm(group, "111111111111111111", speech());
            assertEquals(new DiscordToMinecraftAudioBridge.Metrics(3, 2, 1), bridge.metrics());
        }
        assertEquals(1, encoder.closed);
    }

    @Test
    void apiShutdownAndBridgeCloseReleaseEncoders() {
        var encoder = new Encoder();
        StaticAudioChannel channel = proxy(StaticAudioChannel.class, Map.of(
                "setBypassGroupIsolation", args -> null, "clearTargets", args -> null,
                "isClosed", args -> false, "send", args -> null, "flush", args -> null));
        VoicechatServerApi api = proxy(VoicechatServerApi.class, Map.of(
                "createStaticAudioChannel", args -> channel, "createEncoder", args -> encoder,
                "getConnectionOf", args -> null));
        try (var bridge = new DiscordToMinecraftAudioBridge()) {
            bridge.setApi(api);
            UUID group = UUID.randomUUID();
            bridge.updateTargets(Map.of(UUID.randomUUID(), group));
            bridge.updateParticipants(Map.of(group, List.of(new DiscordPresenceTracker.Participant("111111111111111111", "Alice"))));
            bridge.acceptPcm(group, "111111111111111111", speech());
            bridge.setApi(null);
            assertEquals(1, encoder.closed);
        }
        assertEquals(1, encoder.closed);
    }

    private static final class Encoder implements OpusEncoder {
        int encoded, closed;
        @Override public byte[] encode(short[] pcm) {
            assertFalse(isClosed()); assertEquals(960, pcm.length); encoded++; return new byte[]{1};
        }
        @Override public void resetState() {}
        @Override public boolean isClosed() { return closed > 0; }
        @Override public void close() { closed++; }
    }

    private static byte[] speech() {
        byte[] pcm = new byte[3840];
        pcm[0] = 4;
        return pcm;
    }

    @Test void individualStreamsMatchRosterAndIsolateGroupsWithSilenceAndDepartureCleanup() {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        UUID player = UUID.randomUUID(), otherPlayer = UUID.randomUUID();
        Map<UUID, Set<VoicechatConnection>> targets = new HashMap<>();
        Map<UUID, Encoder> encoders = new HashMap<>();
        Map<UUID, AtomicInteger> packets = new HashMap<>(), flushes = new HashMap<>();
        Map<UUID, VoicechatConnection> connections = Map.of(
                player, proxy(VoicechatConnection.class, Map.of("isConnected", args -> true)),
                otherPlayer, proxy(VoicechatConnection.class, Map.of("isConnected", args -> true)));
        UUID[] creating = new UUID[1];
        VoicechatServerApi api = proxy(VoicechatServerApi.class, Map.of(
                "getConnectionOf", args -> connections.get(args[0]),
                "createEncoder", args -> { var e = new Encoder(); encoders.put(creating[0], e); return e; },
                "createStaticAudioChannel", args -> {
                    UUID id = (UUID) args[0]; creating[0] = id;
                    var recipients = new HashSet<VoicechatConnection>(); targets.put(id, recipients);
                    packets.put(id, new AtomicInteger()); flushes.put(id, new AtomicInteger());
                    return proxy(StaticAudioChannel.class, Map.of(
                            "setBypassGroupIsolation", a -> null,
                            "clearTargets", a -> { recipients.clear(); return null; },
                            "addTarget", a -> { recipients.add((VoicechatConnection) a[0]); return null; },
                            "isClosed", a -> false,
                            "send", a -> packets.get(id).incrementAndGet(),
                            "flush", a -> flushes.get(id).incrementAndGet()));
                }));
        var alice = new DiscordPresenceTracker.Participant("111111111111111111", "Alice");
        var bob = new DiscordPresenceTracker.Participant("222222222222222222", "Bob");
        UUID a = VirtualDiscordRoster.memberId(first, alice.id());
        UUID b = VirtualDiscordRoster.memberId(first, bob.id());
        UUID c = VirtualDiscordRoster.memberId(second, alice.id());
        try (var bridge = new DiscordToMinecraftAudioBridge()) {
            bridge.setApi(api);
            bridge.updateTargets(Map.of(player, first, otherPlayer, second));
            bridge.updateParticipants(Map.of(first, List.of(alice, bob), second, List.of(alice)));
            bridge.acceptPcm(first, alice.id(), new byte[3840]);
            assertTrue(encoders.isEmpty(), "Silence must not allocate a speaker stream");
            bridge.acceptPcm(first, alice.id(), speech());
            bridge.acceptPcm(first, bob.id(), speech());
            bridge.acceptPcm(second, alice.id(), speech());
            assertEquals(Set.of(a, b, c), encoders.keySet());
            assertEquals(Set.of(connections.get(player)), targets.get(a));
            assertEquals(targets.get(a), targets.get(b));
            assertEquals(Set.of(connections.get(otherPlayer)), targets.get(c));
            bridge.acceptPcm(first, alice.id(), new byte[3840]);
            bridge.acceptPcm(first, alice.id(), new byte[3840]);
            assertEquals(1, packets.get(a).get());
            assertEquals(1, flushes.get(a).get(), "Flush once, not continuously through silence");
            bridge.acceptPcm(first, alice.id(), speech());
            assertEquals(2, packets.get(a).get());
            bridge.updateParticipants(Map.of(first, List.of(bob), second, List.of(alice)));
            assertEquals(1, encoders.get(a).closed);
            assertTrue(targets.get(a).isEmpty());
            bridge.acceptPcm(first, alice.id(), speech());
            assertEquals(2, packets.get(a).get(), "Ignore departed users' stale audio callbacks");
            bridge.updateTargets(Map.of(player, second, otherPlayer, second));
            assertEquals(1, encoders.get(b).closed);
            assertEquals(Set.copyOf(connections.values()), targets.get(c));
        }
        encoders.values().forEach(e -> assertEquals(1, e.closed));
        targets.values().forEach(t -> assertTrue(t.isEmpty()));
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Map<String, Function<Object[], Object>> handlers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (object, method, args) -> {
            if (method.getName().equals("hashCode")) return System.identityHashCode(object);
            if (method.getName().equals("equals")) return object == args[0];
            var handler = handlers.get(method.getName());
            if (handler == null) throw new AssertionError(method.getName());
            return handler.apply(args);
        });
    }
}
