package org.createvc.voicebridge;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.List;

/** Operator-facing setup. Secret-bearing arguments are deliberately console-only. */
public final class BotCommands {
    static boolean isConsole(CommandSourceStack source) {
        return source.source == source.getServer() && source.getEntity() == null && source.hasPermission(4);
    }

    public static LiteralArgumentBuilder<CommandSourceStack> create(BooleanSupplier reload, Supplier<List<String>> readyIds) {
        return Commands.literal("bot")
                .executes(context -> {
                    context.getSource().sendSuccess(() -> Component.literal(
                            "Bot setup: /svcvc discord bot list | invite <slot> | remove <slot>. "
                                    + "Add tokens only in the server console: svcvc discord bot add <token>. "
                                    + "Console/panel history may retain tokens; never enter them in player chat."), false);
                    return 1;
                })
                .then(Commands.literal("add")
                        .executes(context -> {
                            context.getSource().sendFailure(Component.literal(
                                    "Use svcvc discord bot add <token> in the server console only. "
                                            + "Warning: console/panel history may retain the token. The JSON file is the safer alternative."));
                            return 0;
                        })
                        .then(Commands.argument("token", StringArgumentType.greedyString())
                                .requires(BotCommands::isConsole)
                                .executes(context -> {
                                    CommandSourceStack source = context.getSource();
                                    String token = StringArgumentType.getString(context, "token");
                                    source.sendSuccess(() -> Component.literal(BotProfiles.NOTICE),false);
                                    source.sendSuccess(() -> Component.literal("Validating bot with Discord; token hidden."), false);
                                    DiscordBotSetup.validate(token).whenComplete((application, error) -> source.getServer().execute(() -> {
                                        if (error != null) {
                                            source.sendFailure(Component.literal("Bot not added: Discord validation failed. "
                                                    + "Check the bot token or retry later; existing configuration is unchanged."));
                                            return;
                                        }
                                        try {
                                            int slot = DiscordTokenConfig.addBotToken(token);
                                            source.sendSuccess(() -> Component.literal("Bot saved in slot " + slot + "."), false);
                                            sendInvite(source, slot, application, DiscordTokenConfig.load().guildId);
                                            applyChanges(source, reload);
                                        } catch (IOException exception) {
                                            source.sendFailure(Component.literal("Unable to save bot: check for a duplicate token or configuration/file errors."));
                                        }
                                    }));
                                    return 1;
                                })))
                .then(Commands.literal("list").executes(context -> {
                    var source = context.getSource();
                    try {
                        var data = DiscordTokenConfig.load();
                        var ids = readyIds.get();
                        source.sendSuccess(() -> Component.literal("Configured bots: " + data.botTokens.size()
                                + "; max active: " + data.maxIdentities + ". Slots are one-based; removing a bot renumbers later slots."), false);
                        for (int i = 0; i < data.botTokens.size(); i++) {
                            int slot = i + 1;
                            String status = !data.enabled || i >= data.maxIdentities ? "inactive"
                                    : i < ids.size() && !ids.get(i).isBlank() ? "READY (bot " + ids.get(i) + ")" : "not ready";
                            source.sendSuccess(() -> Component.literal("Slot " + slot + ": " + status
                                    + "; [Get invite]").withStyle(style -> style.withClickEvent(
                                            new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/svcvc discord bot invite " + slot))), false);
                        }
                        return 1;
                    } catch (IOException exception) { return configFailure(source); }
                }))
                .then(Commands.literal("invite").then(Commands.argument("slot", IntegerArgumentType.integer(1))
                        .executes(context -> {
                            var source = context.getSource();
                            int slot = IntegerArgumentType.getInteger(context, "slot");
                            try {
                                var data = DiscordTokenConfig.load();
                                if (slot > data.botTokens.size()) return missingSlot(source);
                                DiscordBotSetup.validate(data.botTokens.get(slot - 1)).whenComplete((application, error) ->
                                        source.getServer().execute(() -> {
                                            if (error != null) source.sendFailure(Component.literal(
                                                    "Could not validate slot " + slot + " with Discord. Check its token or retry later."));
                                            else sendInvite(source, slot, application, data.guildId);
                                        }));
                                source.sendSuccess(() -> Component.literal("Looking up bot application for slot " + slot + "..."), false);
                                return 1;
                            } catch (IOException exception) { return configFailure(source); }
                        })))
                .then(Commands.literal("remove").then(Commands.argument("slot", IntegerArgumentType.integer(1))
                        .executes(context -> {
                            var source = context.getSource();
                            int slot = IntegerArgumentType.getInteger(context, "slot");
                            try {
                                if (slot > DiscordTokenConfig.load().botTokens.size()) return missingSlot(source);
                                DiscordTokenConfig.removeBotToken(slot);
                                source.sendSuccess(() -> Component.literal("Removed slot " + slot
                                        + "; later slots renumbered. The bot is not removed from Discord."), false);
                                applyChanges(source, reload);
                                return 1;
                            } catch (IOException exception) { return configFailure(source); }
                        })));
    }

    private static void sendInvite(CommandSourceStack source, int slot, DiscordBotSetup.Application application, String guildId) {
        String url = application.inviteUrl(guildId);
        source.sendSuccess(() -> Component.literal("Invite bot in slot " + slot + ": " + url)
                .withStyle(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url))), false);
        source.sendSuccess(() -> Component.literal("A Discord administrator must approve the invite. "
                + "Enable Server Members Intent in the Developer Portal, then run /svcvc discord reload after inviting."), false);
    }

    private static int missingSlot(CommandSourceStack source) {
        source.sendFailure(Component.literal("No bot configured in that slot. Use /svcvc discord bot list."));
        return 0;
    }

    private static void applyChanges(CommandSourceStack source, BooleanSupplier reload) {
        if (!reload.getAsBoolean()) {
            source.sendFailure(Component.literal("Configuration saved, but gateway update failed; check server logs."));
        } else {
            source.sendSuccess(() -> Component.literal(BridgeConfig.settings().enabled
                    ? "Gateway restart requested. Use /svcvc discord status to check readiness."
                    : "Discord is disabled. Finish setup, then use /svcvc discord config enabled true."), false);
        }
    }

    private static int configFailure(CommandSourceStack source) {
        source.sendFailure(Component.literal("Unable to read/write the local Discord configuration. Contents hidden."));
        return 0;
    }

    private BotCommands() {}
}
