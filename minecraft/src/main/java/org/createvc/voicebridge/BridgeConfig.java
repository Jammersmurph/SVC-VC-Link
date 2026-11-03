package org.createvc.voicebridge;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server-only configuration: secrets must never be sent to clients or logged. */
public final class BridgeConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.IntValue MAX_IDENTITIES;
    public static final ModConfigSpec.BooleanValue PRESENCE_MESSAGES;
    public static final ModConfigSpec.BooleanValue PRESENCE_ACTION_BAR;
    public static final ModConfigSpec.BooleanValue PRESENCE_GROUP_LIST;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("Enable the experimental Discord gateway and manual channel synchronization.");
        ENABLED = builder.define("enabled", false);
        MAX_IDENTITIES = builder.comment("Maximum concurrently assigned Minecraft identities (1–30).")
                .defineInRange("maxIdentities", 30, 1, 30);
        PRESENCE_MESSAGES = builder.comment("Tell SVC group members when human Discord participants join or leave their call.")
                .define("discordPresenceMessages", true);
        PRESENCE_ACTION_BAR = builder.comment("Show the group's Discord roster and recent speakers in the action bar (may overlap other mods).")
                .define("discordPresenceActionBar", true);
        PRESENCE_GROUP_LIST = builder.comment("Show human Discord participants as client-only entries in the normal SVC group list (SVC 2.6.x adapter).")
                .define("discordPresenceGroupList", true);
        SPEC = builder.build();
    }

    private BridgeConfig() {}
}
