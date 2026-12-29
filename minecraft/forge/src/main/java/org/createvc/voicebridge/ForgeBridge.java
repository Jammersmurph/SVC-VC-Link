package org.createvc.voicebridge;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod(SvcVcLink.MOD_ID)
public final class ForgeBridge {
    public ForgeBridge() {
        DiscordTokenConfig.configDirectory = FMLPaths.CONFIGDIR.get();
        var bridge = new SvcVcLink();
        var bus = MinecraftForge.EVENT_BUS;
        bus.addListener((ServerStartedEvent event) -> bridge.onServerStarted(event.getServer()));
        bus.addListener((ServerStoppingEvent event) -> bridge.onServerStopping(event.getServer()));
        bus.addListener((RegisterCommandsEvent event) -> bridge.registerCommands(event.getDispatcher()));
        bus.addListener((TickEvent.ServerTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) bridge.onServerTick(event.getServer());
        });
    }
}
