package org.createvc.voicebridge;

import net.dv8tion.jda.api.audio.AudioReceiveHandler;
import net.dv8tion.jda.api.audio.CombinedAudio;
import net.dv8tion.jda.api.entities.User;

import java.util.UUID;

/** Receives human Discord speech only; bot-originated bridge audio is filtered to prevent feedback. */
public final class DiscordAudioReceiveHandler implements AudioReceiveHandler {
    private final UUID groupId;
    private final DiscordToMinecraftAudioBridge bridge;

    public DiscordAudioReceiveHandler(UUID groupId, DiscordToMinecraftAudioBridge bridge) {
        this.groupId = groupId;
        this.bridge = bridge;
    }

    @Override
    public boolean canReceiveCombined() {
        return true;
    }

    @Override
    public boolean includeUserInCombinedAudio(User user) {
        return user != null && !user.isBot();
    }

    @Override
    public void handleCombinedAudio(CombinedAudio audio) {
        if (audio == null || audio.getUsers().isEmpty()) return;
        bridge.acceptPcm(groupId, audio.getAudioData(1.0));
    }
}
