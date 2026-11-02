package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audiochannel.StaticAudioChannel;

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
        private GroupAudio(StaticAudioChannel channel) {
            this.channel = channel;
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
                return new GroupAudio(channel);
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

    /** Forward a Discord Opus frame directly; both platforms use 48 kHz Opus packets. */
    public void acceptOpus(UUID groupId, byte[] opusFrame) {
        if (groupId == null || opusFrame == null || opusFrame.length == 0) return;
        GroupAudio audio;
        synchronized (this) { audio = groups.get(groupId); }
        if (audio == null) return;
        synchronized (audio) {
            if (!audio.channel.isClosed()) audio.channel.send(opusFrame.clone());
        }
    }

    private synchronized void clear() {
        for (GroupAudio audio : groups.values()) {
            synchronized (audio) {
                audio.channel.clearTargets();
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
