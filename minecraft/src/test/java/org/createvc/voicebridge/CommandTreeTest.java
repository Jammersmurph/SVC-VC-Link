package org.createvc.voicebridge;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSourceStack;
import org.junit.jupiter.api.Test;
import java.util.Set;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

class CommandTreeTest {
    private static Set<String> names(CommandNode<CommandSourceStack> node) {
        return node.getChildren().stream().map(CommandNode::getName).collect(Collectors.toSet());
    }

    @Test void platformCommandsHaveNoDefaultProviderOrAliases() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        new SvcVcLink().registerCommands(dispatcher);
        assertEquals(Set.of("svcvc", "vc"), names(dispatcher.getRoot()));
        var players = dispatcher.getRoot().getChild("vc");
        assertTrue(players.canUse(null));
        assertEquals(Set.of("group","help","whisper","togglewhisper","discord","fluxer"), names(players));
        assertEquals(Set.of("create","list","join","info","leave","remove"), names(players.getChild("group")));
        for (String input : Set.of("vc group create \"The Crew\" \"\" isolated true",
                "vc group create friends", "vc group join 3 \"some words\"", "vc group remove 1",
                "vc discord start 123456789012345678", "vc fluxer start 123456789012345678", "vc togglewhisper")) {
            var parse = dispatcher.parse(input, (CommandSourceStack)null);
            assertFalse(parse.getReader().canRead(), input);
            assertNotNull(parse.getContext().getCommand(), input);
        }
        var root = dispatcher.getRoot().getChild("svcvc");
        assertSame(ServerPlatform.ADMIN, root.getRequirement());
        assertEquals(Set.of("discord", "fluxer"), names(root));
        for (String provider : Set.of("discord", "fluxer")) {
            assertEquals(Set.of("start","stop","status","participants"), names(players.getChild(provider)));
            assertTrue(names(players.getChild(provider).getChild("participants")).isEmpty());
            var branch = root.getChild(provider);
            assertEquals(Set.of("config", "bot", "status", "sync", "reload", "participants"), names(branch));
            assertEquals(Set.of("groups", "settings"), names(branch.getChild("participants")));
            assertTrue(branch.canUse(null));
            for (var child : branch.getChildren()) {
                if (child.getName().equals("participants")) {
                    assertTrue(child.canUse(null));
                    child.getChildren().forEach(node -> assertSame(ServerPlatform.ADMIN, node.getRequirement()));
                } else assertSame(ServerPlatform.ADMIN, child.getRequirement());
            }
            assertEquals(Set.of("list", "add", "invite", "remove"), names(branch.getChild("bot")));
            var settings = names(branch.getChild("config"));
            if (provider.equals("fluxer")) assertTrue(settings.remove("instance"));
            assertEquals(Set.of("guild", "category", "enabled", "maxBots", "privateRoles", "show"), settings);
        }
    }

    @Test void callersWithMatchingNamesAndNumericIdsStaySeparate() {
        var discord = new DiscordPresenceTracker.Participant("123456789012345678", "Player");
        var fluxer = new DiscordPresenceTracker.Participant("fluxer:123456789012345678", "Player");
        var both = java.util.List.of(discord, fluxer);
        assertEquals(java.util.List.of(fluxer), DiscordPresenceTracker.Platform.FLUXER.select(both));
        assertEquals(java.util.List.of(discord), DiscordPresenceTracker.Platform.DISCORD.select(both));
    }
}
