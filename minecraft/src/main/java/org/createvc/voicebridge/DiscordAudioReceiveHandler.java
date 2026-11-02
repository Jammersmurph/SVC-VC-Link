package org.createvc.voicebridge;

import net.dv8tion.jda.api.audio.AudioReceiveHandler;
import net.dv8tion.jda.api.audio.CombinedAudio;
import net.dv8tion.jda.api.audio.UserAudio;
import net.dv8tion.jda.api.entities.User;

import java.util.UUID;

/** Receives human Discord speech only; bot-originated bridge audio is filtered to prevent feedback. */
public final class DiscordAudioReceiveHandler implements AudioReceiveHandler {
    private final UUID groupId;
    private final DiscordToMinecraftAudioBridge bridge;
    private final java.util.function.Consumer<String> speakingListener;

    public DiscordAudioReceiveHandler(UUID groupId, DiscordToMinecraftAudioBridge bridge) {
        this(groupId, bridge, ignored -> {});
    }

    public DiscordAudioReceiveHandler(UUID groupId, DiscordToMinecraftAudioBridge bridge,
                                      java.util.function.Consumer<String> speakingListener) {
        this.groupId = groupId;
        this.bridge = bridge;
        this.speakingListener = speakingListener;
    }

    @Override
    public boolean canReceiveCombined() {
        return true;
    }

    @Override
    public boolean canReceiveUser() { return true; }

    @Override
    public void handleUserAudio(UserAudio audio) {
        if (audio == null || !includeUserInCombinedAudio(audio.getUser())) return;
        if (hasSpeech(audio.getAudioData(1.0))) speakingListener.accept(audio.getUser().getId());
    }

    static boolean hasSpeech(byte[] pcm) {
        if (pcm == null || pcm.length != 3840) return false;
        for (int i = 0; i < pcm.length; i += 2) {
            short sample = (short) (((pcm[i] & 0xFF) << 8) | (pcm[i + 1] & 0xFF));
            if (Math.abs((int) sample) > 256) return true;
        }
        return false;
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
