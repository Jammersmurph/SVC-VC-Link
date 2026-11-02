package org.createvc.voicebridge;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DiscordPresenceCacheTest {
    @Test void voiceOnlyCacheDoesNotRequireTheEntireGuildMemberListAndExcludesBots() {
        User human = proxy(User.class, Map.of("isBot", false));
        User bot = proxy(User.class, Map.of("isBot", true));
        Member alice = proxy(Member.class, Map.of("getUser", human, "getId", "111111111111111111", "getEffectiveName", "Alice"));
        Member bridgeBot = proxy(Member.class, Map.of("getUser", bot));
        VoiceChannel channel = proxy(VoiceChannel.class, Map.of("getMembers", List.of(alice, bridgeBot)));
        Guild guild = proxy(Guild.class, Map.of("getVoiceChannelById", channel));
        UUID group = UUID.randomUUID();
        var result = DiscordBotManager.cachedParticipants(guild, Map.of(group, "222222222222222222"));
        assertEquals(List.of(new DiscordPresenceTracker.Participant("111111111111111111", "Alice")), result.get(group));
        // Any call to isLoaded() fails this mock: VOICE caching never promises a full guild cache.
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Map<String, Object> values) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (object, method, args) -> {
            if (!values.containsKey(method.getName())) throw new AssertionError("Unexpected cache requirement: " + method.getName());
            return values.get(method.getName());
        });
    }
}
