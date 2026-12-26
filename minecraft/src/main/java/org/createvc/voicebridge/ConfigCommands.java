package org.createvc.voicebridge;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.function.BooleanSupplier;

/** Non-secret configuration available to operators without opening server files. */
public final class ConfigCommands {
    public static LiteralArgumentBuilder<CommandSourceStack> create(BooleanSupplier reload, Runnable sync) {
        var command = Commands.literal("config").executes(context -> {
            context.getSource().sendSuccess(() -> Component.literal(
                    "Discord: /svcvc discord config show | guild <id> | category <id> | enabled <true|false> | maxBots <count> "
                            + "| privateRoles <list|add|remove|clear>. " + SHARED_HELP), false);
            return 1;
        });
        command.then(Commands.literal("show").executes(context -> {
            try {
                var data = DiscordTokenConfig.load();
                context.getSource().sendSuccess(() -> Component.literal("Discord guild=" + data.guildId
                        + "; category=" + data.categoryId + "; enabled=" + BridgeConfig.settings().enabled
                        + "; maxBots=" + BridgeConfig.settings().maxIdentities + "; configured bots=" + data.botTokens.size()
                         + "; owned channels=" + data.channelMappings.size()
                         + "; privateGroupRoleIds=" + data.privateGroupRoleIds
                        + "; presenceMessages=" + BridgeConfig.settings().messages
                        + "; presenceActionBar=" + BridgeConfig.settings().actionBar
                        + "; presenceGroupList=" + BridgeConfig.settings().groupList), false);
                return 1;
            } catch (IOException exception) { return failure(context.getSource(), "Cannot read Discord configuration; contents hidden."); }
        }));
        command.then(privateRoles(context -> {
            try {
                var roles = DiscordTokenConfig.load().privateGroupRoleIds;
                context.getSource().sendSuccess(() -> Component.literal("Private-group roles: " + roles
                        + ". Administrators always have access; an empty list means administrators and bridge bots only."), false);
                return 1;
            } catch (IOException exception) { return failure(context.getSource(), "Cannot read private-group role settings."); }
        }, (source, operation, roleId) -> editPrivateRole(source, operation, roleId, sync)));
        for (String field : new String[]{"guild", "category"}) {
            command.then(Commands.literal(field).then(Commands.argument("id", StringArgumentType.word())
                    .executes(context -> {
                        var source = context.getSource();
                        if (BridgeConfig.settings().enabled) return failure(source, "Disable Discord first: /svcvc discord config enabled false");
                        try {
                            DiscordTokenConfig.setDestination(field, StringArgumentType.getString(context, "id"));
                            source.sendSuccess(() -> Component.literal("Saved Discord " + field + ". "
                                    + (field.equals("guild") ? "If the guild changed, its old category was cleared; set category next. " : "")
                                    + "Use /svcvc discord bot invite <slot>, then enable Discord when setup is complete."), false);
                            return 1;
                        } catch (IOException exception) {
                            // These helpers never include credentials or file contents in messages.
                            return failure(source, "Cannot change destination. Use a 17–20 digit ID, "
                                    + "clean up existing owned channels first, and check configuration/file permissions.");
                        }
                    })));
        }
        command.then(Commands.literal("enabled").then(Commands.argument("value", BoolArgumentType.bool())
                .executes(context -> {
                    var source = context.getSource();
                    boolean value = BoolArgumentType.getBool(context, "value");
                    if (value) {
                        try {
                            var data = DiscordTokenConfig.load();
                            if (data.guildId.isEmpty() || data.categoryId.isEmpty() || data.botTokens.isEmpty()) {
                                return failure(source, "Set guild, category and at least one bot before enabling Discord.");
                            }
                        } catch (IOException exception) { return failure(source, "Cannot read Discord configuration; contents hidden."); }
                    }
                    try {
                        BridgeConfig.configure(DiscordTokenConfig.path(), "enabled", value);
                    } catch (IOException | RuntimeException exception) {
                        return failure(source, "Could not save bridge settings; check file permissions.");
                    }
                    boolean applied = reload.getAsBoolean();
                    source.sendSuccess(() -> Component.literal("Discord enabled=" + value + " saved. "
                            + (applied ? "Gateway update requested." : "Gateway update failed; check logs.")), false);
                    return applied ? 1 : 0;
                })));
        command.then(Commands.literal("maxBots").then(Commands.argument("count", IntegerArgumentType.integer(1))
                .executes(context -> {
                    var source = context.getSource();
                    int value = IntegerArgumentType.getInteger(context, "count");
                    try {
                        BridgeConfig.configure(DiscordTokenConfig.path(), "maxIdentities", value);
                    } catch (IOException | RuntimeException exception) {
                        return failure(source, "Could not save bridge settings; check file permissions.");
                    }
                    boolean applied = reload.getAsBoolean();
                    source.sendSuccess(() -> Component.literal("Discord bot capacity=" + value + " saved. "
                            + (applied ? "Gateway update requested." : "Gateway update failed; check logs.")), false);
                    return applied ? 1 : 0;
                })));
        return withPresence(command);
    }

    @FunctionalInterface
    interface RoleEditor {
        int edit(CommandSourceStack source, String operation, String roleId);
    }

    static LiteralArgumentBuilder<CommandSourceStack> privateRoles(Command<CommandSourceStack> list, RoleEditor editor) {
        var roles = Commands.literal("privateRoles").then(Commands.literal("list").executes(list));
        for (String operation : new String[]{"add", "remove"}) {
            roles.then(Commands.literal(operation).then(Commands.argument("roleId", StringArgumentType.word())
                    .executes(context -> editor.edit(context.getSource(), operation, StringArgumentType.getString(context, "roleId")))));
        }
        return roles.then(Commands.literal("clear").executes(context -> editor.edit(context.getSource(), "clear", null)));
    }

    static final String SHARED_HELP = "Shared across both platforms: /svcvc config "
            + "presenceMessages | presenceActionBar | presenceGroupList <true|false>.";

    static LiteralArgumentBuilder<CommandSourceStack> withPresence(LiteralArgumentBuilder<CommandSourceStack> command) {
        for (String setting : new String[]{"presenceMessages", "presenceActionBar", "presenceGroupList"}) {
            command.then(Commands.literal(setting).then(Commands.argument("value", BoolArgumentType.bool())
                    .executes(context -> {
                        boolean value = BoolArgumentType.getBool(context, "value");
                        try {
                            BridgeConfig.configure(DiscordTokenConfig.path(), setting, value);
                        } catch (IOException | RuntimeException exception) {
                            return failure(context.getSource(), "Could not save presence settings; check file permissions.");
                        }
                        context.getSource().sendSuccess(() -> Component.literal(setting + "=" + value + " saved for both platforms."), false);
                        return 1;
                    })));
        }
        return command;
    }

    private static int failure(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }

    private static int editPrivateRole(CommandSourceStack source, String operation, String roleId, Runnable sync) {
        if (roleId != null && !roleId.matches("[0-9]{17,20}")) return failure(source, "Use a Discord role ID (17–20 digits).");
        try {
            DiscordTokenConfig.editPrivateRole(operation, roleId);
            sync.run();
            source.sendSuccess(() -> Component.literal("Private-group roles saved; channel synchronization requested. "
                    + "No restart required. Check /svcvc discord status and sync logs for completion."), false);
            return 1;
        } catch (IOException exception) {
            return failure(source, "Cannot save private-group roles. Use valid role IDs, not @everyone (maximum 30 roles).");
        }
    }

    private ConfigCommands() {}
}
