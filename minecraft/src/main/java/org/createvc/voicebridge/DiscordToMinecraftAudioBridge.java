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
 * Receives mixed Discord group audio and relays it to the live SVC group members.
 * One bridge channel and Opus encoder are maintained per active Minecraft group.
 */
public final class DiscordToMinecraftAudioBridge implements AutoCloseable {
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
                    removed.channel.clearTargets();
                    removed.encoder.close();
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

    /** Accept one JDA 20 ms stereo PCM frame, downmix, encode, and send it to the SVC group. */
    public void accept(UUID groupId, byte[] stereoPcm) {
        if (groupId == null || stereoPcm == null) return;
        short[] mono = downmixStereoPcm(stereoPcm);
        if (mono == null) return;
        GroupAudio audio;
        synchronized (this) { audio = groups.get(groupId); }
        if (audio == null) return;
        synchronized (audio) {
            if (audio.channel.isClosed() || audio.encoder.isClosed()) return;
            byte[] opus = audio.encoder.encode(mono);
            if (opus != null && opus.length > 0) audio.channel.send(opus);
        }
    }

    /** JDA provides 48 kHz, 16-bit, stereo, signed big-endian PCM: 960 samples per channel. */
    static short[] downmixStereoPcm(byte[] pcm) {
        if (pcm == null || pcm.length != 3840) return null;
        short[] mono = new short[960];
        for (int i = 0; i < mono.length; i++) {
            int offset = i * 4;
            short left = (short) (((pcm[offset] & 0xFF) << 8) | (pcm[offset + 1] & 0xFF));
            short right = (short) (((pcm[offset + 2] & 0xFF) << 8) | (pcm[offset + 3] & 0xFF));
            mono[i] = (short) (((int) left + (int) right) / 2);
        }
        return mono;
    }

    private synchronized void clear() {
        for (GroupAudio audio : groups.values()) {
            synchronized (audio) {
                audio.channel.clearTargets();
                audio.encoder.close();
            }
        }
        groups.clear();
    }

    @Override
    public synchronized void close() {
        clear();
        api = null;
    }
}
