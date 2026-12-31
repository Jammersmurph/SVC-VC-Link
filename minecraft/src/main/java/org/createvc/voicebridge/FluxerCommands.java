package org.createvc.voicebridge;

import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

final class FluxerCommands {
    private final Path path;
    private final BooleanSupplier reload;
    private final Supplier<List<String>> ready;

    FluxerCommands(Path path, BooleanSupplier reload, Supplier<List<String>> ready) {
        this.path = path;
        this.reload = reload;
        this.ready = ready;
    }

    LiteralArgumentBuilder<CommandSourceStack> bots() {
        var cmd = Commands.literal("bot").executes(c -> {
            say(c.getSource(),BotCommands.help("fluxer"));
            return 1;
        });
        cmd.then(BotCommands.add("fluxer", (source, token) -> lookup(source, 0, token)));
        cmd.then(Commands.literal("list").executes(c -> {
            var source = c.getSource();
            try {
                var cfg = FluxerConfig.load(path);
                var ids = ready.get();
                say(source,"Fluxer bots: " + cfg.botTokens.size() + "; max active: " + cfg.maxIdentities);
                for (int i = 0; i < cfg.botTokens.size(); i++) {
                    int slot = i + 1;
                    String status = !cfg.enabled || i >= cfg.maxIdentities ? "inactive"
                            : i < ids.size() && !ids.get(i).isBlank() ? "READY (" + ids.get(i) + ")" : "not ready";
                    link(source,"Slot " + slot + ": " + status + " [Get invite]",ClickEvent.Action.RUN_COMMAND,
                            "/svcvc fluxer bot invite " + slot);
                }
                return 1;
            } catch (IOException | RuntimeException e) { return failure(source); }
        }));
        cmd.then(Commands.literal("invite").then(Commands.argument("slot",CommandArguments.POSITIVE)
                .executes(c -> lookup(c.getSource(),IntegerArgumentType.getInteger(c,"slot"),null))));
        cmd.then(Commands.literal("remove").then(Commands.argument("slot",CommandArguments.POSITIVE)
                .executes(c -> {
                    try {
                        var cfg = FluxerConfig.remove(path,IntegerArgumentType.getInteger(c,"slot"));
                        say(c.getSource(),"Removed local slot; later slots renumbered. The bot remains in the Fluxer guild.");
                        return apply(c.getSource(),cfg);
                    } catch (IOException | RuntimeException e) { return failure(c.getSource()); }
                })));
        return cmd;
    }

    private int lookup(CommandSourceStack source, int slot, String supplied) {
        try {
            var cfg = FluxerConfig.load(path);
            if (slot > cfg.botTokens.size()) return error(source,"No Fluxer bot in that slot.");
            String token = slot == 0 ? supplied : cfg.botTokens.get(slot - 1);
            if (slot == 0 && cfg.botTokens.contains(token))
                return error(source,"Duplicate Fluxer token.");
            say(source,"Validating bot with Fluxer; token hidden.");
            Thread.startVirtualThread(() -> {
                try {
                    String url = FluxerBotSetup.validate(cfg,token);
                    source.getServer().execute(() -> {
                        try {
                            int number = slot == 0 ? FluxerConfig.add(path,cfg,token) : slot;
                            if (slot == 0) say(source,"Bot saved in slot " + number + ".");
                            link(source,"Invite Fluxer bot in slot " + number + ": " + url,ClickEvent.Action.OPEN_URL,url);
                            say(source,"Approve the invite in Fluxer, then run /svcvc fluxer reload.");
                            if (slot == 0 && cfg.enabled) apply(source,cfg);
                        } catch (IOException | RuntimeException e) { failure(source); }
                    });
                } catch (Exception e) {
                    source.getServer().execute(() -> error(source,"Fluxer validation failed. Check the instance, bot token and code grant settings."));
                }
            });
            return 1;
        } catch (IOException | RuntimeException e) { return failure(source); }
    }

    LiteralArgumentBuilder<CommandSourceStack> config() {
        var cmd = Commands.literal("config").executes(c -> {
            say(c.getSource(),"Fluxer: /svcvc fluxer config show | guild <id> | category <id> | enabled <true|false> "
                    + "| maxBots <count> | privateRoles <list|add|remove|clear>. Set instance in the server console only.");
            return 1;
        });
        cmd.then(Commands.literal("show").executes(c -> {
            try {
                var cfg = FluxerConfig.load(path);
                say(c.getSource(),"Fluxer guild=" + (FluxerConfig.id(cfg.guildId) ? cfg.guildId : "")
                        + "; category=" + (FluxerConfig.id(cfg.categoryId) ? cfg.categoryId : "")
                        + "; enabled=" + cfg.enabled + "; maxBots=" + cfg.maxIdentities
                        + "; configured bots=" + cfg.botTokens.size() + "; owned channels=" + cfg.channelMappings.size()
                        + "; privateGroupRoleIds=" + cfg.privateGroupRoleIds.stream().filter(FluxerConfig::id).toList());
                return 1;
            } catch (IOException | RuntimeException e) { return failure(c.getSource()); }
        }));
        cmd.then(ConfigCommands.privateRoles(c -> {
            try {
                var roles = FluxerConfig.load(path).privateGroupRoleIds.stream().filter(FluxerConfig::id).toList();
                say(c.getSource(),"Fluxer private-group roles: " + roles + ". Administrators always have access.");
                return 1;
            } catch (IOException | RuntimeException e) { return failure(c.getSource()); }
        }, (source,operation,roleId) -> {
            try {
                return apply(source,FluxerConfig.edit(path,cfg -> cfg.editPrivateRole(operation,roleId)));
            } catch (IOException | RuntimeException e) {
                return error(source,"Cannot save Fluxer private-group roles. Use a valid role ID, not @everyone.");
            }
        }));
        for (String field : List.of("instance","guild","category","enabled","maxBots")) {
            var setting = Commands.literal(field);
            // An operator must never be able to redirect existing credentials to another server.
            if (field.equals("instance")) setting.requires(ServerPlatform.CONSOLE);
            var argument = switch (field) {
                case "enabled" -> Commands.argument("value", CommandArguments.FLAG);
                case "maxBots" -> Commands.argument("count", CommandArguments.POSITIVE);
                case "instance" -> Commands.argument("value", CommandArguments.TEXT);
                default -> Commands.argument("id", CommandArguments.WORD);
            };
            cmd.then(setting.then(argument.executes(c -> {
                if (field.equals("instance") && !BotCommands.isConsole(c.getSource()))
                    return error(c.getSource(),"Use the server console only.");
                String value = switch (field) {
                    case "enabled" -> Boolean.toString(BoolArgumentType.getBool(c, "value"));
                    case "maxBots" -> Integer.toString(IntegerArgumentType.getInteger(c, "count"));
                    case "instance" -> StringArgumentType.getString(c, "value");
                    default -> StringArgumentType.getString(c, "id");
                };
                try {
                    var cfg = FluxerConfig.edit(path,data -> change(data,field,value));
                    return apply(c.getSource(),cfg);
                } catch (IOException | RuntimeException e) {
                    return error(c.getSource(),"Check the value and setup. Disable Fluxer and clear managed channels before changing destinations. Set the instance before adding bots.");
                }
            })));
        }
        return cmd;
    }

    static void change(FluxerConfig cfg,String field,String value) {
        if (field.equals("enabled")) {
            if (!value.equals("true") && !value.equals("false")) throw new IllegalArgumentException();
            cfg.enabled = Boolean.parseBoolean(value);
            return;
        }
        if (field.equals("maxBots")) {
            cfg.maxIdentities = Integer.parseInt(value);
            return;
        }
        if (cfg.enabled || !cfg.channelMappings.isEmpty()) throw new IllegalStateException();
        if (field.equals("instance")) {
            if (!cfg.botTokens.isEmpty()) throw new IllegalStateException();
            cfg.instance = FluxerConfig.secure(value,"https").toString().replaceAll("/+$","");
            cfg.apiUrl = cfg.gatewayUrl = cfg.guildId = cfg.categoryId = cfg.owner = "";
            cfg.privateGroupRoleIds = List.of();
        } else if (!FluxerConfig.id(value)) throw new IllegalArgumentException();
        else if (field.equals("guild")) {
            if (!value.equals(cfg.guildId)) {
                cfg.guildId = value;
                cfg.categoryId = "";
                cfg.privateGroupRoleIds = List.of();
            }
        } else cfg.categoryId = value;
    }

    private int apply(CommandSourceStack source, FluxerConfig cfg) {
        if (!reload.getAsBoolean()) return failure(source);
        say(source,cfg.enabled ? "Fluxer restarting. Check /svcvc fluxer status." : "Saved. Fluxer is disabled.");
        return 1;
    }

    private static void say(CommandSourceStack source,String message) {
        source.sendSystemMessage(Component.literal(message));
    }

    private static void link(CommandSourceStack source,String label,ClickEvent.Action action,String value) {
        source.sendSystemMessage(ServerPlatform.link(label, action, value));
    }

    private static int failure(CommandSourceStack source) {
        return error(source,"Check the Fluxer slot and svcvclink.json. Configuration contents hidden.");
    }

    private static int error(CommandSourceStack source,String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}
