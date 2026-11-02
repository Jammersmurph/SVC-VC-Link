package org.createvc.voicebridge;

import net.neoforged.fml.ModContainer;
import java.io.IOException;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;

/** Minecraft-first entrypoint. Discord/audio integration remains disabled until verified. */
@Mod(SvcDvcLink.MOD_ID)
public final class SvcDvcLink {
    public static final String MOD_ID = "svcdvclink";

    public SvcDvcLink(ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, BridgeConfig.SPEC);
        try {
            DiscordTokenConfig.load(); // Validates local credentials without exposing them.
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to initialize SVC-DVC Discord token configuration; see docs/DISCORD-CONFIG.md");
        }
    }
}
