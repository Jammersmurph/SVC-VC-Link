package org.createvc.voicebridge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** SVC's public API exposes persistence read-only; never access group passwords. */
@Mixin(targets = "de.maxhenkel.voicechat.voice.server.Group", remap = false)
public interface PersistentGroupAccessor {
    @Accessor("persistent")
    void svcdvclink$setPersistent(boolean persistent);
}
