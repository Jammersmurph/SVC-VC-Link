package org.createvc.voicebridge;

import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DiscordChannelOccupancyTest {
    @Test void onlyHumansKeepCallsOpen() {
        Member bot = member(true), human = member(false);
        assertFalse(DiscordChannelManager.hasHumanParticipants(null));
        assertFalse(DiscordChannelManager.hasHumanParticipants(channel(List.of())));
        assertFalse(DiscordChannelManager.hasHumanParticipants(channel(List.of(bot))));
        assertTrue(DiscordChannelManager.hasHumanParticipants(channel(List.of(bot, human))));
        assertTrue(DiscordChannelManager.hasHumanParticipants(channel(List.of(human))));
    }

    private static Member member(boolean bot) {
        return proxy(Member.class, Map.of("getUser", proxy(User.class, Map.of("isBot", bot))));
    }

    private static VoiceChannel channel(List<Member> members) {
        return proxy(VoiceChannel.class, Map.of("getMembers", members));
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Map<String, Object> values) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (object, method, args) -> {
            if (!values.containsKey(method.getName())) throw new AssertionError(method.getName());
            return values.get(method.getName());
        });
    }
}
