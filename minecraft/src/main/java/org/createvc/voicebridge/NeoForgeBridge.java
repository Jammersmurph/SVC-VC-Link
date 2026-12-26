package org.createvc.voicebridge;

import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod(SvcVcLink.MOD_ID)
public final class NeoForgeBridge {
    public NeoForgeBridge() {
        DiscordTokenConfig.configDirectory = FMLPaths.CONFIGDIR.get();
        var bridge = new SvcVcLink();
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, e -> bridge.onServerStarted(e.getServer()));
        NeoForge.EVENT_BUS.addListener(ServerStoppingEvent.class, e -> bridge.onServerStopping(e.getServer()));
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> bridge.registerCommands(e.getDispatcher()));
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, e -> bridge.onServerTick(e.getServer()));
    }
}
