package org.createvc.voicebridge;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server-only configuration: secrets must never be sent to clients or logged. */
public final class BridgeConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.IntValue MAX_IDENTITIES;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Enable the experimental Discord gateway and manual channel synchronization.");
        ENABLED = builder.define("enabled", false);
        MAX_IDENTITIES = builder.comment("Maximum concurrently assigned Minecraft identities (1–30).")
                .defineInRange("maxIdentities", 30, 1, 30);
        SPEC = builder.build();
    }

    private BridgeConfig() {}
}
