package org.createvc.voicebridge;

import com.mojang.brigadier.arguments.BoolArgumentType;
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
                    "Config: /svcdvc config show | guild <id> | category <id> | enabled <true|false> | maxBots <1–30> "
                            + "| privateRoles <list|add|remove|clear> | presenceMessages <true|false> | presenceActionBar <true|false> | presenceGroupList <true|false>. "
                            + "Disable the bridge before changing destinations. Tokens are never shown."), false);
            return 1;
        });
        command.then(Commands.literal("show").executes(context -> {
            try {
                var data = DiscordTokenConfig.load();
                context.getSource().sendSuccess(() -> Component.literal("Discord guild=" + data.guildId
                        + "; category=" + data.categoryId + "; enabled=" + BridgeConfig.ENABLED.get()
                        + "; maxBots=" + BridgeConfig.MAX_IDENTITIES.get() + "; configured bots=" + data.botTokens.size()
                         + "; owned channels=" + data.channelMappings.size()
                         + "; privateGroupRoleIds=" + data.privateGroupRoleIds
                        + "; presenceMessages=" + BridgeConfig.PRESENCE_MESSAGES.get()
                        + "; presenceActionBar=" + BridgeConfig.PRESENCE_ACTION_BAR.get()
                        + "; presenceGroupList=" + BridgeConfig.PRESENCE_GROUP_LIST.get()), false);
                return 1;
            } catch (IOException exception) { return failure(context.getSource(), "Cannot read Discord configuration; contents hidden."); }
        }));
        var privateRoles = Commands.literal("privateRoles").then(Commands.literal("list").executes(context -> {
            try {
                var roles = DiscordTokenConfig.load().privateGroupRoleIds;
                context.getSource().sendSuccess(() -> Component.literal("Private-group roles: " + roles
                        + ". Administrators always have access; an empty list means administrators and bridge bots only."), false);
                return 1;
            } catch (IOException exception) { return failure(context.getSource(), "Cannot read private-group role settings."); }
        }));
        for (String operation : new String[]{"add", "remove"}) {
            privateRoles.then(Commands.literal(operation).then(Commands.argument("roleId", StringArgumentType.word())
                    .executes(context -> editPrivateRole(context.getSource(), operation,
                            StringArgumentType.getString(context, "roleId"), sync))));
        }
        privateRoles.then(Commands.literal("clear").executes(context -> editPrivateRole(context.getSource(), "clear", null, sync)));
        command.then(privateRoles);
        for (String field : new String[]{"guild", "category"}) {
            command.then(Commands.literal(field).then(Commands.argument("id", StringArgumentType.word())
                    .executes(context -> {
                        var source = context.getSource();
                        if (BridgeConfig.ENABLED.get()) return failure(source, "Disable the bridge first: /svcdvc config enabled false");
                        try {
                            DiscordTokenConfig.setDestination(field, StringArgumentType.getString(context, "id"));
                            source.sendSuccess(() -> Component.literal("Saved Discord " + field + ". "
                                    + (field.equals("guild") ? "If the guild changed, its old category was cleared; set category next. " : "")
                                    + "Use /svcdvc bot invite <slot>, then enable the bridge when setup is complete."), false);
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
                                return failure(source, "Set guild, category and at least one bot before enabling the bridge.");
                            }
                        } catch (IOException exception) { return failure(source, "Cannot read Discord configuration; contents hidden."); }
                    }
                    boolean previous = BridgeConfig.ENABLED.get();
                    try {
                        BridgeConfig.ENABLED.set(value);
                        BridgeConfig.SPEC.save();
                    } catch (RuntimeException exception) {
                        BridgeConfig.ENABLED.set(previous);
                        return failure(source, "Could not save bridge settings; check file permissions.");
                    }
                    boolean applied = reload.getAsBoolean();
                    source.sendSuccess(() -> Component.literal("Bridge enabled=" + value + " saved. "
                            + (applied ? "Gateway update requested." : "Gateway update failed; check logs.")), false);
                    return applied ? 1 : 0;
                })));
        command.then(Commands.literal("maxBots").then(Commands.argument("count", IntegerArgumentType.integer(1, 30))
                .executes(context -> {
                    var source = context.getSource();
                    int value = IntegerArgumentType.getInteger(context, "count");
                    int previous = BridgeConfig.MAX_IDENTITIES.get();
                    try {
                        BridgeConfig.MAX_IDENTITIES.set(value);
                        BridgeConfig.SPEC.save();
                    } catch (RuntimeException exception) {
                        BridgeConfig.MAX_IDENTITIES.set(previous);
                        return failure(source, "Could not save bridge settings; check file permissions.");
                    }
                    boolean applied = reload.getAsBoolean();
                    source.sendSuccess(() -> Component.literal("Bot capacity=" + value + " saved. "
                            + (applied ? "Gateway update requested." : "Gateway update failed; check logs.")), false);
                    return applied ? 1 : 0;
                })));
        for (String setting : new String[]{"presenceMessages", "presenceActionBar", "presenceGroupList"}) {
            command.then(Commands.literal(setting).then(Commands.argument("value", BoolArgumentType.bool())
                    .executes(context -> {
                        var option = switch (setting) {
                            case "presenceMessages" -> BridgeConfig.PRESENCE_MESSAGES;
                            case "presenceActionBar" -> BridgeConfig.PRESENCE_ACTION_BAR;
                            default -> BridgeConfig.PRESENCE_GROUP_LIST;
                        };
                        boolean value = BoolArgumentType.getBool(context, "value");
                        boolean previous = option.get();
                        try {
                            option.set(value);
                            BridgeConfig.SPEC.save();
                        } catch (RuntimeException exception) {
                            option.set(previous);
                            return failure(context.getSource(), "Could not save presence settings; check file permissions.");
                        }
                        context.getSource().sendSuccess(() -> Component.literal(setting + "=" + value + " saved; no restart needed."), false);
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
                    + "No restart required. Check /svcdvc status and sync logs for completion."), false);
            return 1;
        } catch (IOException exception) {
            return failure(source, "Cannot save private-group roles. Use valid role IDs, not @everyone (maximum 30 roles).");
        }
    }

    private ConfigCommands() {}
}
