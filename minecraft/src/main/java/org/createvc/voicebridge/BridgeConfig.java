package org.createvc.voicebridge;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server-only configuration: secrets must never be sent to clients or logged. */
public final class BridgeConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.IntValue MAX_IDENTITIES;
    public static final ModConfigSpec.ConfigValue<String> GUILD_ID;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Discord integration is disabled until voice API integration is complete.");
        ENABLED = builder.define("enabled", false);
        MAX_IDENTITIES = builder.comment("Maximum concurrently assigned Minecraft identities (1–30).")
                .defineInRange("maxIdentities", 30, 1, 30);
        GUILD_ID = builder.comment("Discord guild snowflake. Empty disables guild targeting.")
                .define("guildId", "");
        SPEC = builder.build();
    }

    private BridgeConfig() {}
}
