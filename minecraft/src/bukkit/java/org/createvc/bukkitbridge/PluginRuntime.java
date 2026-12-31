package org.createvc.bukkitbridge;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.java.JavaPlugin;
import org.createvc.bukkitbridge.ServerPlatform.CommandSourceStack;
import org.createvc.bukkitbridge.ServerPlatform.MinecraftServer;

import java.util.List;

/** Runs behind the bootstrap's private library loader. Uses only public Bukkit APIs. */
public final class PluginRuntime implements Runnable, AutoCloseable, TabExecutor {
    private final MinecraftServer server;
    private final SvcVcLink bridge = new SvcVcLink();
    private final CommandDispatcher<CommandSourceStack> commands = new CommandDispatcher<>();

    public PluginRuntime(JavaPlugin plugin) { server = new MinecraftServer(plugin); }

    @Override public void run() {
        var plugin = server.plugin;
        var service = plugin.getServer().getServicesManager().load(BukkitVoicechatService.class);
        if (service == null) throw new IllegalStateException("Missing Simple Voice Chat service");
        bridge.registerCommands(commands);
        var command = plugin.getCommand("svcvc");
        command.setExecutor(this);
        command.setTabCompleter(this);
        var placeholder = plugin.getCommand("vc");
        placeholder.setExecutor((sender, cmd, alias, args) -> true);
        placeholder.setTabCompleter((sender, cmd, alias, args) -> List.of());
        bridge.onServerStarted(server);
        service.registerPlugin(new VoicechatIntegration());
        server.scheduler.tick(() -> {
            server.ticks++;
            bridge.onServerTick(server);
        });
    }

    private static String input(String[] args) {
        return args.length == 0 ? "svcvc" : "svcvc " + String.join(" ", args);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String alias, String[] args) {
        if (sender instanceof org.bukkit.entity.Player)
            server.scheduler.command(() -> execute(sender, args));
        else execute(sender, args);
        return true;
    }

    private void execute(CommandSender sender, String[] args) {
        var source = new CommandSourceStack(sender, server);
        try {
            commands.execute(input(args), source);
        } catch (CommandSyntaxException invalid) {
            // Brigadier exceptions can contain the original input, including credentials.
            source.sendFailure(ServerPlatform.Component.literal("Invalid command or insufficient permission. Use /svcvc for help."));
        } catch (RuntimeException | LinkageError failure) {
            source.sendFailure(ServerPlatform.Component.literal("Voice bridge command failed. Check the server configuration."));
            server.plugin.getLogger().warning("Command failed: " + failure.getClass().getSimpleName());
        }
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        var source = new CommandSourceStack(sender, server);
        if (!ServerPlatform.isAdmin(source)) return List.of();
        var parsed = commands.parse(input(args), source);
        var parent = parsed.getContext().findSuggestionContext(input(args).length()).parent;
        return commands.getCompletionSuggestions(parsed).join().getList().stream()
                .map(Suggestion::getText)
                .filter(text -> parent.getChild(text) == null || parent.getChild(text).canUse(source))
                .toList();
    }

    @Override public void close() {
        VoicechatIntegration.setMembershipChangeListener(null);
        VoicechatIntegration.setMicrophonePacketListener(null);
        VoicechatIntegration.setGroupRetention(null);
        VoicechatIntegration.setServerApiListener(null);
        VoicechatIntegration.setPlayerConnectionListener(null);
        VoicechatIntegration.setGroupEventScheduler(ignored -> {});
        bridge.onServerStopping(server);
    }
}
