package org.createvc.voicebridge;

import net.dv8tion.jda.api.audio.UserAudio;
import net.dv8tion.jda.api.entities.User;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiscordAudioReceiveHandlerTest {
    @Test void speakingIndicatorIgnoresBotsSilenceAndInvalidFrames() {
        List<String> speakers = new ArrayList<>();
        try (var bridge = new DiscordToMinecraftAudioBridge()) {
            var handler = new DiscordAudioReceiveHandler(java.util.UUID.randomUUID(), bridge, speakers::add);
            assertFalse(handler.canReceiveCombined());
            assertTrue(handler.canReceiveUser());
            short[] speech = new short[1920];
            speech[0] = 1000;
            handler.handleUserAudio(new UserAudio(user(true), speech));
            handler.handleUserAudio(new UserAudio(user(false), new short[1920]));
            handler.handleUserAudio(null);
            assertTrue(speakers.isEmpty());
            assertEquals(1, bridge.metrics().received(), "Only human audio reaches the bridge");
            handler.handleUserAudio(new UserAudio(user(false), speech));
            assertEquals(2, bridge.metrics().received(), "Individual human speech is forwarded");
            assertEquals(List.of("111111111111111111"), speakers);
            assertFalse(DiscordAudioReceiveHandler.hasSpeech(new byte[1]));
            assertFalse(handler.includeUserInCombinedAudio(user(true)));
            assertFalse(handler.includeUserInCombinedAudio(null));
        }
    }

    @Test void handlesBigEndianPcmAndNegativeSampleExtremes() {
        byte[] pcm = new byte[3840];
        pcm[0] = (byte) 0x80;
        assertTrue(DiscordAudioReceiveHandler.hasSpeech(pcm));
        pcm[0] = 0;
        pcm[1] = 1;
        assertFalse(DiscordAudioReceiveHandler.hasSpeech(pcm));
    }

    private static User user(boolean bot) {
        return (User) Proxy.newProxyInstance(User.class.getClassLoader(), new Class<?>[]{User.class}, (object, method, args) -> {
            return switch (method.getName()) {
                case "isBot" -> bot;
                case "getId" -> "111111111111111111";
                default -> throw new AssertionError(method.getName());
            };
        });
    }
}
