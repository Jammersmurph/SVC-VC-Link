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
        assertEquals(Set.of("svcvc"), names(dispatcher.getRoot()));
        var root = dispatcher.getRoot().getChild("svcvc");
        assertEquals(Set.of("participants", "discord", "fluxer"), names(root));
        assertEquals(Set.of("groups", "settings"), names(root.getChild("participants")));
        for (String provider : Set.of("discord", "fluxer")) {
            var branch = root.getChild(provider);
            assertEquals(Set.of("config", "bot", "status", "sync", "reload"), names(branch));
            assertEquals(Set.of("list", "add", "invite", "remove"), names(branch.getChild("bot")));
            var settings = names(branch.getChild("config"));
            if (provider.equals("fluxer")) assertTrue(settings.remove("instance"));
            assertEquals(Set.of("guild", "category", "enabled", "maxBots", "privateRoles", "show"), settings);
        }
    }
}
