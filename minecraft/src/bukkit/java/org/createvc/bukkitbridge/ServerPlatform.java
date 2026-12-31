package org.createvc.bukkitbridge;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.UUID;

/** The small Minecraft-facing surface used by the shared command and presence code. */
final class ServerPlatform {
    static final Class<?> RECIPIENT = Player.class;
    static final java.util.function.Predicate<CommandSourceStack> ADMIN = ServerPlatform::isAdmin;
    static final java.util.function.Predicate<CommandSourceStack> CONSOLE = ServerPlatform::isConsole;
    static Player recipient(ServerPlayer player) { return player.handle; }
    static boolean isConsole(CommandSourceStack source) { return source.sender == Bukkit.getConsoleSender(); }
    static boolean canAddBot(CommandSourceStack source) {
        return isConsole(source) || (source.sender instanceof Player && isAdmin(source));
    }
    static boolean isAdmin(CommandSourceStack source) {
        return isConsole(source) || (source.sender instanceof Player player && player.isOp());
    }
    static String playerName(ServerPlayer player) { return player.handle.getName(); }
    static Component link(String label, ClickEvent.Action action, String value) {
        return new Component(label, new ClickEvent(action, value));
    }

    static final class MinecraftServer {
        final JavaPlugin plugin;
        int ticks;
        final BridgeScheduler scheduler;
        MinecraftServer(JavaPlugin plugin) {
            this.plugin = plugin;
            scheduler = BridgeScheduler.create(plugin);
        }
        int getTickCount() { return ticks; }
        void execute(Runnable task) {
            if (plugin.isEnabled()) scheduler.execute(task);
        }
        MinecraftServer getPlayerList() { return this; }
        ServerPlayer getPlayer(UUID id) {
            var player = Bukkit.getPlayer(id);
            return player == null ? null : new ServerPlayer(player, scheduler);
        }
        List<ServerPlayer> getPlayers() {
            return Bukkit.getOnlinePlayers().stream().map(p -> new ServerPlayer(p, scheduler)).toList();
        }
    }

    record ServerPlayer(Player handle, BridgeScheduler scheduler) {
        UUID getUUID() { return handle.getUniqueId(); }
        void sendSystemMessage(Component message, boolean actionBar) {
            scheduler.player(handle, () -> handle.spigot().sendMessage(
                    actionBar ? ChatMessageType.ACTION_BAR : ChatMessageType.CHAT, new TextComponent(message.text)));
        }
        void sendSystemMessage(Component message) { scheduler.player(handle, () -> handle.sendMessage(message.text)); }
    }

    static final class Commands {
        static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
            return LiteralArgumentBuilder.literal(name);
        }
        static <T> RequiredArgumentBuilder<CommandSourceStack,T> argument(String name, ArgumentType<T> type) {
            return RequiredArgumentBuilder.argument(name, type);
        }
    }

    record ClickEvent(Action action, String value) {
        enum Action { OPEN_URL, RUN_COMMAND }
    }

    record Component(String text, ClickEvent click) {
        static Component literal(String text) { return new Component(text, null); }
        static Component empty() { return literal(""); }
    }

    record CommandSourceStack(CommandSender sender, MinecraftServer server) {
        MinecraftServer getServer() { return server; }
        ServerPlayer getPlayerOrException() throws CommandSyntaxException {
            if (sender instanceof Player player) return new ServerPlayer(player, server.scheduler);
            throw new SimpleCommandExceptionType(() -> "Player required").create();
        }
        void sendFailure(Component message) { sendSystemMessage(message); }
        void sendSystemMessage(Component result) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(result.text);
                return;
            }
            server.scheduler.player(player, () -> reply(player, result));
        }
        private static void reply(Player player, Component result) {
            if (result.click == null) {
                player.sendMessage(result.text);
                return;
            }
            var text = new TextComponent(result.text);
            var action = net.md_5.bungee.api.chat.ClickEvent.Action.valueOf(result.click.action.name());
            text.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(action, result.click.value));
            player.spigot().sendMessage(text);
        }
    }
}
