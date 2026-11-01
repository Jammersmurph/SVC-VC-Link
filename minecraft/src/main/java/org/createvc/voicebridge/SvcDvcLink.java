package org.createvc.voicebridge;

import net.neoforged.fml.common.Mod;

/** NeoForge entrypoint; SVC hooks will be added after API verification. */
@Mod(SvcDvcLink.MOD_ID)
public final class SvcDvcLink {
    public static final String MOD_ID = "svcdvclink";

    public SvcDvcLink() {
        // No networking or audio side effects in foundation release.
    }
}
