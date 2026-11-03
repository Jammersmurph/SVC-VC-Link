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
 * Relays individual Discord speakers with the same identity used by the native SVC roster.
 */
public final class DiscordToMinecraftAudioBridge implements AutoCloseable {
    public record Metrics(long received, long sent, long dropped) {}
    private final java.util.concurrent.atomic.AtomicLong received = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong sent = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong dropped = new java.util.concurrent.atomic.AtomicLong();
    private record Speaker(UUID groupId, String userId) {}
    private static final class GroupAudio {
        private final StaticAudioChannel channel;
        private final OpusEncoder encoder;
        private boolean talking;
        private GroupAudio(StaticAudioChannel channel, OpusEncoder encoder) {
            this.channel = channel;
            this.encoder = encoder;
        }
    }

    private final Map<Speaker, GroupAudio> streams = new HashMap<>();
    private final Map<UUID, Set<UUID>> membersByGroup = new HashMap<>();
    private final Set<Speaker> participants = new HashSet<>();
    private VoicechatServerApi api;

    public synchronized void setApi(VoicechatServerApi api) {
        if (this.api == api) return;
        clear();
        this.api = api;
    }

    /** Reconcile static audio-channel targets from the current live SVC membership snapshot. */
    public synchronized void updateTargets(Map<UUID, UUID> playerGroups) {
        if (api == null) return;
        membersByGroup.clear();
        playerGroups.forEach((player, group) ->
                membersByGroup.computeIfAbsent(group, ignored -> new HashSet<>()).add(player));

        for (Speaker speaker : new ArrayList<>(streams.keySet())) {
            if (!membersByGroup.containsKey(speaker.groupId())) {
                release(streams.remove(speaker));
            } else {
                updateTargets(streams.get(speaker), speaker.groupId());
            }
        }
    }

    /** Cache-only human roster: reject stale callbacks and release departed speakers. */
    public synchronized void updateParticipants(Map<UUID, java.util.List<DiscordPresenceTracker.Participant>> roster) {
        participants.clear();
        roster.forEach((group, people) -> people.forEach(person -> participants.add(new Speaker(group, person.id()))));
        for (Speaker speaker : new ArrayList<>(streams.keySet())) {
            if (!participants.contains(speaker)) release(streams.remove(speaker));
        }
    }

    private void updateTargets(GroupAudio audio, UUID groupId) {
        audio.channel.clearTargets();
        for (UUID playerId : membersByGroup.get(groupId)) {
            var connection = api.getConnectionOf(playerId);
            if (connection != null && connection.isConnected()) audio.channel.addTarget(connection);
        }
    }

    /** Downmix one JDA 48 kHz stereo PCM frame and encode it for Simple Voice Chat. */
    public synchronized void acceptPcm(UUID groupId, String userId, byte[] stereoPcm) {
        received.incrementAndGet();
        Speaker speaker = new Speaker(groupId, userId);
        if (api == null || !participants.contains(speaker) || !membersByGroup.containsKey(groupId)) {
            dropped.incrementAndGet(); return;
        }
        short[] mono = StereoPcmConverter.downmix(stereoPcm);
        if (mono == null) { dropped.incrementAndGet(); return; }
        GroupAudio audio = streams.get(speaker);
        if (!DiscordAudioReceiveHandler.hasSpeech(stereoPcm)) {
            if (audio != null && audio.talking) {
                audio.channel.flush();
                audio.encoder.resetState();
                audio.talking = false;
            }
            return;
        }
        if (audio == null) {
            UUID id = VirtualDiscordRoster.memberId(groupId, userId);
            // Never impersonate an actual Minecraft player, even on a synthetic UUID collision.
            if (membersByGroup.values().stream().anyMatch(players -> players.contains(id))) {
                dropped.incrementAndGet(); return;
            }
            StaticAudioChannel channel = api.createStaticAudioChannel(id);
            if (channel != null) {
                channel.setBypassGroupIsolation(true);
                audio = new GroupAudio(channel, api.createEncoder());
                updateTargets(audio, groupId);
                streams.put(speaker, audio);
            }
        }
        if (audio == null) { dropped.incrementAndGet(); return; }
        synchronized (audio) {
            if (audio.channel.isClosed() || audio.encoder.isClosed()) { dropped.incrementAndGet(); return; }
            byte[] opus = audio.encoder.encode(mono);
            if (opus != null && opus.length > 0) {
                audio.channel.send(opus);
                audio.talking = true;
                sent.incrementAndGet();
            } else dropped.incrementAndGet();
        }
    }

    public Metrics metrics() { return new Metrics(received.get(), sent.get(), dropped.get()); }

    private static void release(GroupAudio audio) {
        synchronized (audio) {
            if (audio.talking && !audio.channel.isClosed()) audio.channel.flush();
            audio.channel.clearTargets();
            audio.encoder.close();
        }
    }

    private synchronized void clear() {
        for (GroupAudio audio : streams.values()) {
            release(audio);
        }
        streams.clear();
        membersByGroup.clear();
        participants.clear();
    }

    @Override
    public synchronized void close() {
        clear();
        api = null;
    }
}
