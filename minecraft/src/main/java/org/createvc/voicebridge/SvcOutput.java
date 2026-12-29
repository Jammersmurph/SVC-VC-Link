package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.ServerLevel;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** One speaker channel in SVC 2.6; one channel per listener with the same speaker ID in 2.4/2.5. */
final class SvcOutput {
    private static final Method LEGACY = legacyFactory();
    private final StaticAudioChannel shared;
    private final Map<UUID, StaticAudioChannel> listeners = new HashMap<>();
    private final Map<UUID, StaticAudioChannel> previous = new HashMap<>();
    private final VoicechatServerApi api;
    private final UUID id;

    private static Method legacyFactory() {
        try {
            VoicechatServerApi.class.getMethod("createStaticAudioChannel", UUID.class);
            return null;
        } catch (NoSuchMethodException legacy) {
            try {
                return VoicechatServerApi.class.getMethod("createStaticAudioChannel",
                        UUID.class, ServerLevel.class, VoicechatConnection.class);
            } catch (NoSuchMethodException incompatible) {
                throw new IllegalStateException("Unsupported SVC audio API", incompatible);
            }
        }
    }

    static SvcOutput create(VoicechatServerApi api, UUID id) {
        if (LEGACY != null) return new SvcOutput(api, id, null);
        var channel = api.createStaticAudioChannel(id);
        return channel == null ? null : new SvcOutput(api, id, channel);
    }

    SvcOutput(VoicechatServerApi api, UUID id, StaticAudioChannel shared) {
        this.api = api;
        this.id = id;
        this.shared = shared;
        if (shared != null) shared.setBypassGroupIsolation(true);
    }

    void clearTargets() {
        if (shared != null) shared.clearTargets();
        else {
            previous.clear();
            previous.putAll(listeners);
            listeners.clear();
        }
    }

    void addTarget(VoicechatConnection connection) {
        if (shared != null) {
            shared.addTarget(connection);
            return;
        }
        var player = connection.getPlayer();
        var listener = player.getUuid();
        var channel = previous.remove(listener);
        try {
            if (channel == null || channel.isClosed()) {
                channel = (StaticAudioChannel) LEGACY.invoke(api, id, player.getServerLevel(), connection);
            }
            if (channel != null) listeners.put(listener, channel);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot create SVC listener channel", failure);
        }
    }

    boolean isClosed() { return shared != null && shared.isClosed(); }
    void send(byte[] frame) {
        if (shared != null) shared.send(frame);
        else listeners.values().forEach(channel -> channel.send(frame));
    }
    void flush() {
        if (shared != null) shared.flush();
        else listeners.values().forEach(StaticAudioChannel::flush);
    }
}
