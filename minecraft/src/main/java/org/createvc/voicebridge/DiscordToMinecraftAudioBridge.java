package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;
import de.maxhenkel.voicechat.api.opus.OpusEncoder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Receives mixed Discord group PCM and relays it to the live SVC group members.
 * One static channel and mono Opus encoder are maintained per active Minecraft group.
 */
public final class DiscordToMinecraftAudioBridge implements AutoCloseable {
    public record Metrics(long received, long sent, long dropped) {}
    private final java.util.concurrent.atomic.AtomicLong received = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong sent = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong dropped = new java.util.concurrent.atomic.AtomicLong();
    private static final class GroupAudio {
        private final StaticAudioChannel channel;
        private final OpusEncoder encoder;
        private GroupAudio(StaticAudioChannel channel, OpusEncoder encoder) {
            this.channel = channel;
            this.encoder = encoder;
        }
    }

    private final Map<UUID, GroupAudio> groups = new HashMap<>();
    private VoicechatServerApi api;

    public synchronized void setApi(VoicechatServerApi api) {
        if (this.api == api) return;
        clear();
        this.api = api;
    }

    /** Reconcile static audio-channel targets from the current live SVC membership snapshot. */
    public synchronized void updateTargets(Map<UUID, UUID> playerGroups) {
        if (api == null) return;
        Map<UUID, Set<UUID>> membersByGroup = new HashMap<>();
        playerGroups.forEach((player, group) ->
                membersByGroup.computeIfAbsent(group, ignored -> new HashSet<>()).add(player));

        for (UUID oldGroup : new ArrayList<>(groups.keySet())) {
            if (!membersByGroup.containsKey(oldGroup)) {
                GroupAudio removed = groups.remove(oldGroup);
                if (removed != null) {
                    release(removed);
                }
            }
        }

        membersByGroup.forEach((groupId, playerIds) -> {
            GroupAudio audio = groups.computeIfAbsent(groupId, id -> {
                UUID channelId = UUID.nameUUIDFromBytes(
                        ("svcdvclink:discord:" + id).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                StaticAudioChannel channel = api.createStaticAudioChannel(channelId);
                if (channel == null) return null;
                channel.setBypassGroupIsolation(true);
                return new GroupAudio(channel, api.createEncoder());
            });
            if (audio == null) return;
            synchronized (audio) {
                audio.channel.clearTargets();
                for (UUID playerId : playerIds) {
                    var connection = api.getConnectionOf(playerId);
                    if (connection != null && connection.isConnected()) audio.channel.addTarget(connection);
                }
            }
        });
    }

    /** Downmix one JDA 48 kHz stereo PCM frame and encode it for Simple Voice Chat. */
    public void acceptPcm(UUID groupId, byte[] stereoPcm) {
        received.incrementAndGet();
        if (groupId == null) { dropped.incrementAndGet(); return; }
        short[] mono = StereoPcmConverter.downmix(stereoPcm);
        if (mono == null) { dropped.incrementAndGet(); return; }
        GroupAudio audio;
        synchronized (this) { audio = groups.get(groupId); }
        if (audio == null) { dropped.incrementAndGet(); return; }
        synchronized (audio) {
            if (audio.channel.isClosed() || audio.encoder.isClosed()) { dropped.incrementAndGet(); return; }
            byte[] opus = audio.encoder.encode(mono);
            if (opus != null && opus.length > 0) {
                audio.channel.send(opus);
                sent.incrementAndGet();
            } else dropped.incrementAndGet();
        }
    }

    public Metrics metrics() { return new Metrics(received.get(), sent.get(), dropped.get()); }

    private static void release(GroupAudio audio) {
        synchronized (audio) {
            audio.channel.clearTargets();
            audio.encoder.close();
        }
    }

    private synchronized void clear() {
        for (GroupAudio audio : groups.values()) {
            release(audio);
        }
        groups.clear();
    }

    @Override
    public synchronized void close() {
        clear();
        api = null;
    }
}
