package org.createvc.voicebridge;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;

/** Minecraft-first entrypoint. Discord/audio integration remains disabled until verified. */
@Mod(SvcDvcLink.MOD_ID)
public final class SvcDvcLink {
    public static final String MOD_ID = "svcdvclink";

    public SvcDvcLink(ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, BridgeConfig.SPEC);
    }
}
