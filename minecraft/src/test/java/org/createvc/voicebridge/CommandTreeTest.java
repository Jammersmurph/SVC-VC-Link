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
        var placeholder = dispatcher.getRoot().getChild("vc");
        assertTrue(placeholder.getChildren().isEmpty());
        assertNull(placeholder.getRedirect());
        assertEquals(0, assertDoesNotThrow(() -> placeholder.getCommand().run(null)));
        var root = dispatcher.getRoot().getChild("svcvc");
        assertSame(ServerPlatform.ADMIN, root.getRequirement());
        assertEquals(Set.of("discord", "fluxer"), names(root));
        for (String provider : Set.of("discord", "fluxer")) {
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
