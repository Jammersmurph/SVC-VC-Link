package org.createvc.voicebridge;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.io.IOException;

/** Minecraft-first Discord bridge. Discord is opt-in until voice support is ready. */
@Mod(SvcDvcLink.MOD_ID)
public final class SvcDvcLink {
    public static final String MOD_ID = "svcdvclink";
    private DiscordBotManager bots;

    public SvcDvcLink(ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, BridgeConfig.SPEC);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
    }

    private void onServerStarted(ServerStartedEvent event) {
        if (!BridgeConfig.ENABLED.get()) return;
        try {
            DiscordTokenConfig.Data data = DiscordTokenConfig.load();
            if (data.botTokens.isEmpty()) {
                System.out.println("[SVC-DVC-Link] No bot tokens configured; Discord integration remains inactive.");
                return;
            }
            bots = new DiscordBotManager();
            bots.start(data.botTokens, BridgeConfig.MAX_IDENTITIES.get()).whenComplete((count, error) -> {
                if (error != null) {
                    System.err.println("[SVC-DVC-Link] Discord gateway startup failed.");
                } else {
                    System.out.println("[SVC-DVC-Link] Initialized " + count + " Discord gateway clients (voice not yet enabled).");
                }
            });
        } catch (IOException exception) {
            System.err.println("[SVC-DVC-Link] Unable to load Discord token configuration; integration disabled.");
        }
    }

    private void onServerStopping(ServerStoppingEvent event) {
        if (bots != null) {
            bots.close();
            bots = null;
        }
    }
}
