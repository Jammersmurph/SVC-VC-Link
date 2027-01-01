package org.createvc.voicebridge;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import org.createvc.voicebridge.DiscordPresenceTracker.Platform;

import java.util.*;

final class PlayerCommands {
    private final SvcVcLink bridge;
    private final Map<UUID,Integer> numbers = new HashMap<>();
    private final Map<UUID,UUID> creators = new HashMap<>();
    private int next = 1;

    PlayerCommands(SvcVcLink bridge) { this.bridge = bridge; }

    void clear() {
        numbers.clear();
        creators.clear();
        next = 1;
    }

    LiteralArgumentBuilder<CommandSourceStack> tree() {
        var password = Commands.argument("password", CommandArguments.STRING)
                .executes(c -> group(c, "create", Group.Type.NORMAL, true, false));
        for (var type : List.of(Group.Type.NORMAL, Group.Type.OPEN, Group.Type.ISOLATED)) {
            password.then(Commands.literal(typeName(type))
                    .executes(c -> group(c, "create", type, true, false))
                    .then(Commands.argument("persistent", CommandArguments.FLAG)
                            .executes(c -> group(c, "create", type, true, c.getArgument("persistent", Boolean.class)))));
        }
        var groups = Commands.literal("group").executes(this::help)
                .then(Commands.literal("create").then(Commands.argument("name", CommandArguments.STRING)
                        .executes(c -> group(c, "create", Group.Type.NORMAL, false, false)).then(password)))
                .then(Commands.literal("join").then(Commands.argument("id", CommandArguments.POSITIVE)
                        .executes(c -> group(c, "join", null, false, false))
                        .then(Commands.argument("password", CommandArguments.STRING)
                                .executes(c -> group(c, "join", null, true, false)))))
                .then(Commands.literal("remove").then(Commands.argument("id", CommandArguments.POSITIVE)
                        .executes(c -> group(c, "remove", null, false, false))));
        for (String action : List.of("list", "info", "leave"))
            groups.then(Commands.literal(action).executes(c -> group(c, action, null, false, false)));
        var root = Commands.literal("vc").executes(this::help).then(Commands.literal("help").executes(this::help))
                .then(groups);
        for (String toggle : List.of("whisper", "togglewhisper"))
            root.then(Commands.literal(toggle).executes(c -> bridge.personalCommand(c.getSource(), null, "whisper", null)));
        for (Platform platform : Platform.values()) {
            var provider = Commands.literal(platform.key).executes(this::help)
                    .then(Commands.literal("start")
                            .executes(c -> bridge.personalCommand(c.getSource(), platform, "start", null))
                            .then(Commands.argument("userId", CommandArguments.WORD).executes(c ->
                                    bridge.personalCommand(c.getSource(), platform, "start", c.getArgument("userId", String.class)))));
            for (String action : List.of("stop", "status", "participants"))
                provider.then(Commands.literal(action).executes(c -> bridge.personalCommand(c.getSource(), platform, action, null)));
            root.then(provider);
        }
        return root;
    }

    private int help(CommandContext<CommandSourceStack> context) {
        return reply(context.getSource(), """
                /vc group list | info | leave | remove <id>
                /vc group create <name> [password] [normal|open|isolated] [persistent]
                /vc group join <id> [password]
                Quote spaces. Use "" for no password. Commands may appear in logs and history.
                /vc <discord|fluxer> start <your user ID> | stop | status | participants
                /vc whisper — toggle whispering during a personal session""");
    }

    static int reply(CommandSourceStack source, String message) {
        source.sendSystemMessage(Component.literal(message));
        return 1;
    }

    static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }

    private static String typeName(Group.Type type) {
        return type == Group.Type.OPEN ? "open" : type == Group.Type.ISOLATED ? "isolated" : "normal";
    }

    private String description(Group group) {
        return "#" + numbers.computeIfAbsent(group.getId(), ignored -> next++) + " " + group.getName()
                + " (" + typeName(group.getType())
                + (group.hasPassword() ? ", password required" : "") + (group.isPersistent() ? ", persistent" : "") + ")";
    }

    // SVC's public setGroup bypasses password validation. Compare in place and fail closed
    // on unsupported wrappers. Never cache the password or include it in channel metadata.
    static boolean accepts(Group group, String password) {
        if (!group.hasPassword()) return true;
        if (password == null || password.isBlank()) return false;
        try {
            Object nativeGroup = group.getClass().getMethod("getGroup").invoke(group);
            return password.equals(nativeGroup.getClass().getMethod("getPassword").invoke(nativeGroup));
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return false; }
    }

    private int group(CommandContext<CommandSourceStack> context, String action, Group.Type type,
                      boolean supplied, boolean persistent) throws CommandSyntaxException {
        var source = context.getSource();
        UUID player = source.getPlayerOrException().getUUID();
        VoicechatServerApi api = bridge.voiceApi();
        if (api == null) return fail(source, "Simple Voice Chat is unavailable.");
        try {
            if (!api.getServerConfig().getBoolean("enable_groups", true)) return fail(source, "Groups are disabled.");
            var connection = api.getConnectionOf(player);
            if (connection == null) return fail(source, "Voice chat is not ready.");
            var current = connection.getGroup();
            if (action.equals("info") || action.equals("leave")) {
                if (current == null) return fail(source, "You are not in a group.");
                if (action.equals("info")) {
                    var names = source.getServer().getPlayerList().getPlayers().stream().filter(p -> {
                        var other = api.getConnectionOf(p.getUUID());
                        return other != null && other.getGroup() != null && current.getId().equals(other.getGroup().getId());
                    }).map(ServerPlatform::playerName).toList();
                    return reply(source, description(current) + ": " + String.join(", ", names));
                }
                connection.setGroup(null);
                return api.getConnectionOf(player).getGroup() == null ? reply(source, "Left the voice group.")
                        : fail(source, "Could not leave the group.");
            }
            Map<UUID,Group> visible = new LinkedHashMap<>();
            for (var group : api.getGroups())
                if (!VoicechatIntegration.describe(group).hidden()) visible.put(group.getId(), group);
            numbers.keySet().retainAll(visible.keySet());
            creators.keySet().retainAll(visible.keySet());
            if (action.equals("list")) {
                reply(source, "Voice groups: " + visible.size());
                visible.values().forEach(group -> reply(source, description(group)));
                return 1;
            }
            Group target = null;
            if (!action.equals("create")) {
                int id = context.getArgument("id", Integer.class);
                target = visible.values().stream().filter(g -> Objects.equals(numbers.get(g.getId()), id)).findFirst().orElse(null);
                if (target == null) return fail(source, "Unknown group. Use /vc group list.");
                if (action.equals("remove")) {
                    UUID key = target.getId();
                    if (!player.equals(creators.get(key)) && !ServerPlatform.ADMIN.test(source))
                        return fail(source, "Only the group creator or an operator can remove it.");
                    if (!target.isPersistent() || bridge.occupied(key) || !api.removeGroup(key))
                        return fail(source, "Only empty persistent groups can be removed.");
                    creators.remove(key);
                    numbers.remove(key);
                    return reply(source, "Removed group #" + id + ".");
                }
            }
            if (current != null) return fail(source, "Leave your current group first with /vc group leave.");
            if (!connection.isInstalled() && !bridge.hasSession(player))
                return fail(source, "Start a Discord or Fluxer session first.");
            String password = supplied ? context.getArgument("password", String.class) : null;
            if (password != null && password.isBlank()) password = null;
            if (target == null) {
                String name = context.getArgument("name", String.class);
                if (name.isBlank() || name.length() > 32 || name.chars().anyMatch(Character::isISOControl))
                    return fail(source, "Use a group name of 1–32 visible characters.");
                target = api.groupBuilder().setName(name).setPassword(password).setType(type).setPersistent(persistent).build();
            } else if (!accepts(target, password)) return fail(source, "Missing, incorrect or unverifiable group password.");
            if (target == null) return fail(source, "Could not create the group.");
            connection.setGroup(target);
            var joined = api.getConnectionOf(player).getGroup();
            if (joined == null || !joined.getId().equals(target.getId())) return fail(source, "Could not join the group.");
            if (persistent) creators.put(target.getId(), player);
            return reply(source, "Joined " + description(joined));
        } catch (RuntimeException | LinkageError unavailable) {
            return fail(source, "Simple Voice Chat could not complete this group command.");
        }
    }
}
