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
                "send", args -> { packets.incrementAndGet(); return null; }));
        VoicechatServerApi api = proxy(VoicechatServerApi.class, Map.of(
                "createStaticAudioChannel", args -> channel, "createEncoder", args -> encoder,
                "getConnectionOf", args -> connection));
        try (var bridge = new DiscordToMinecraftAudioBridge()) {
            bridge.setApi(api);
            UUID player = UUID.randomUUID(), group = UUID.randomUUID();
            bridge.updateTargets(Map.of(player, group));
            bridge.acceptPcm(group, new byte[3840]);
            bridge.updateTargets(Map.of(player, group));
            bridge.acceptPcm(group, new byte[3840]);
            assertEquals(0, encoder.closed);
            assertEquals(2, encoder.encoded);
            assertEquals(2, packets.get());
            assertEquals(1, targets.size());
            bridge.updateTargets(Map.of());
            assertEquals(1, encoder.closed);
            assertTrue(targets.isEmpty());
            bridge.acceptPcm(group, new byte[3840]);
            assertEquals(new DiscordToMinecraftAudioBridge.Metrics(3, 2, 1), bridge.metrics());
        }
        assertEquals(1, encoder.closed);
    }

    @Test
    void apiShutdownAndBridgeCloseReleaseEncoders() {
        var encoder = new Encoder();
        StaticAudioChannel channel = proxy(StaticAudioChannel.class, Map.of(
                "setBypassGroupIsolation", args -> null, "clearTargets", args -> null));
        VoicechatServerApi api = proxy(VoicechatServerApi.class, Map.of(
                "createStaticAudioChannel", args -> channel, "createEncoder", args -> encoder,
                "getConnectionOf", args -> null));
        try (var bridge = new DiscordToMinecraftAudioBridge()) {
            bridge.setApi(api);
            bridge.updateTargets(Map.of(UUID.randomUUID(), UUID.randomUUID()));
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
