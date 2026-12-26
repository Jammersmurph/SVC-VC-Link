package org.createvc.voicebridge;

import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;

public final class FabricBridge implements DedicatedServerModInitializer {
    @Override public void onInitializeServer() {
        DiscordTokenConfig.configDirectory = FabricLoader.getInstance().getConfigDir();
        var bridge = new SvcVcLink();
        ServerLifecycleEvents.SERVER_STARTED.register(bridge::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(bridge::onServerStopping);
        ServerTickEvents.END_SERVER_TICK.register(bridge::onServerTick);
        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) ->
                bridge.registerCommands(dispatcher));
    }
}
