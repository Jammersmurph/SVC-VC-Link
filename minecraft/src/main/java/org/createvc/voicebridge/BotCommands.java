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

/** Shared operator and local-console onboarding. */
public final class BotCommands {
    static String help(String provider) {
        return "/svcvc " + provider + " bot add <token> | list | invite <slot> | remove <slot>. "
                + "Command history and logs may retain tokens. Use the private configuration file to avoid this.";
    }

    static LiteralArgumentBuilder<CommandSourceStack> add(String provider,
            java.util.function.ToIntBiFunction<CommandSourceStack, String> validate) {
        return Commands.literal("add").requires(ServerPlatform.ADMIN)
                .executes(c -> {
                    c.getSource().sendFailure(Component.literal(help(provider)));
                    return 0;
                })
                .then(Commands.argument("token", CommandArguments.TEXT).executes(c -> {
                    var source = c.getSource();
                    if (!ServerPlatform.canAddBot(source)) {
                        source.sendFailure(Component.literal("Use an operator account or the server console."));
                        return 0;
                    }
                    String token = StringArgumentType.getString(c, "token").strip();
                    if (token.isBlank() || token.chars().anyMatch(Character::isWhitespace)) {
                        source.sendFailure(Component.literal(help(provider)));
                        return 0;
                    }
                    source.sendSystemMessage(Component.literal(BotProfiles.NOTICE));
                    return validate.applyAsInt(source, token);
                }));
    }
    static boolean isConsole(CommandSourceStack source) {
        return ServerPlatform.isConsole(source);
    }

    public static LiteralArgumentBuilder<CommandSourceStack> create(BooleanSupplier reload, Supplier<List<String>> readyIds) {
        return Commands.literal("bot")
                .executes(context -> {
                    context.getSource().sendSystemMessage(Component.literal(help("discord")));
                    return 1;
                })
                .then(add("discord", (source, token) -> {
                    source.sendSystemMessage(Component.literal("Validating bot with Discord; token hidden."));
                    DiscordBotSetup.validate(token).whenComplete((application, error) -> source.getServer().execute(() -> {
                        if (error != null) {
                            source.sendFailure(Component.literal("Bot not added: Discord validation failed. "
                                    + "Check the bot token or retry later; existing configuration is unchanged."));
                            return;
                        }
                        try {
                            int slot = DiscordTokenConfig.addBotToken(token);
                            source.sendSystemMessage(Component.literal("Bot saved in slot " + slot + "."));
                            sendInvite(source, slot, application, DiscordTokenConfig.load().guildId);
                            applyChanges(source, reload);
                        } catch (IOException exception) {
                            source.sendFailure(Component.literal("Unable to save bot: check for a duplicate token or configuration/file errors."));
                        }
                    }));
                    return 1;
                }))
                .then(Commands.literal("list").executes(context -> {
                    var source = context.getSource();
                    try {
                        var data = DiscordTokenConfig.load();
                        var ids = readyIds.get();
                        source.sendSystemMessage(Component.literal("Configured bots: " + data.botTokens.size()
                                + "; max active: " + data.maxIdentities + ". Slots are one-based; removing a bot renumbers later slots."));
                        for (int i = 0; i < data.botTokens.size(); i++) {
                            int slot = i + 1;
                            String status = !data.enabled || i >= data.maxIdentities ? "inactive"
                                    : i < ids.size() && !ids.get(i).isBlank() ? "READY (bot " + ids.get(i) + ")" : "not ready";
                            source.sendSystemMessage(ServerPlatform.link("Slot " + slot + ": " + status
                                    + "; [Get invite]", ClickEvent.Action.RUN_COMMAND, "/svcvc discord bot invite " + slot));
                        }
                        return 1;
                    } catch (IOException exception) { return configFailure(source); }
                }))
                .then(Commands.literal("invite").then(Commands.argument("slot", CommandArguments.POSITIVE)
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
                                source.sendSystemMessage(Component.literal("Looking up bot application for slot " + slot + "..."));
                                return 1;
                            } catch (IOException exception) { return configFailure(source); }
                        })))
                .then(Commands.literal("remove").then(Commands.argument("slot", CommandArguments.POSITIVE)
                        .executes(context -> {
                            var source = context.getSource();
                            int slot = IntegerArgumentType.getInteger(context, "slot");
                            try {
                                if (slot > DiscordTokenConfig.load().botTokens.size()) return missingSlot(source);
                                DiscordTokenConfig.removeBotToken(slot);
                                source.sendSystemMessage(Component.literal("Removed slot " + slot
                                        + "; later slots renumbered. The bot is not removed from Discord."));
                                applyChanges(source, reload);
                                return 1;
                            } catch (IOException exception) { return configFailure(source); }
                        })));
    }

    private static void sendInvite(CommandSourceStack source, int slot, DiscordBotSetup.Application application, String guildId) {
        String url = application.inviteUrl(guildId);
        source.sendSystemMessage(ServerPlatform.link("Invite bot in slot " + slot + ": " + url,
                ClickEvent.Action.OPEN_URL, url));
        source.sendSystemMessage(Component.literal("A Discord administrator must approve the invite. "
                + "Enable Server Members Intent in the Developer Portal, then run /svcvc discord reload after inviting."));
    }

    private static int missingSlot(CommandSourceStack source) {
        source.sendFailure(Component.literal("No bot configured in that slot. Use /svcvc discord bot list."));
        return 0;
    }

    private static void applyChanges(CommandSourceStack source, BooleanSupplier reload) {
        if (!reload.getAsBoolean()) {
            source.sendFailure(Component.literal("Configuration saved, but gateway update failed; check server logs."));
        } else {
            source.sendSystemMessage(Component.literal(BridgeConfig.settings().enabled
                    ? "Gateway restart requested. Use /svcvc discord status to check readiness."
                    : "Discord is disabled. Finish setup, then use /svcvc discord config enabled true."));
        }
    }

    private static int configFailure(CommandSourceStack source) {
        source.sendFailure(Component.literal("Unable to read/write the local Discord configuration. Contents hidden."));
        return 0;
    }

    private BotCommands() {}
}
