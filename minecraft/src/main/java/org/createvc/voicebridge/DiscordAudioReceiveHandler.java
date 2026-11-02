package org.createvc.voicebridge;

import net.dv8tion.jda.api.audio.AudioReceiveHandler;
import net.dv8tion.jda.api.audio.OpusPacket;

import java.util.UUID;
import java.util.Set;

/** Receives human Discord speech only; bot-originated bridge audio is filtered to prevent feedback. */
public final class DiscordAudioReceiveHandler implements AudioReceiveHandler {
    private final UUID groupId;
    private final DiscordToMinecraftAudioBridge bridge;
    private final Set<String> bridgeBotIds;

    public DiscordAudioReceiveHandler(UUID groupId, DiscordToMinecraftAudioBridge bridge, Set<String> bridgeBotIds) {
        this.groupId = groupId;
        this.bridge = bridge;
        this.bridgeBotIds = Set.copyOf(bridgeBotIds);
    }

    @Override
    public boolean canReceiveEncoded() {
        return true;
    }

    @Override
    public void handleEncodedAudio(OpusPacket packet) {
        if (packet == null || bridgeBotIds.contains(Long.toString(packet.getUserId()))) return;
        bridge.acceptOpus(groupId, packet.getOpusAudio());
    }
}
