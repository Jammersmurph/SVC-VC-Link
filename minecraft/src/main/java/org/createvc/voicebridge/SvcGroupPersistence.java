package org.createvc.voicebridge;

import de.maxhenkel.voicechat.api.Group;
import org.createvc.voicebridge.mixin.PersistentGroupAccessor;

/** Small version-specific adapter for SVC 2.6.x; no passwords are read or reconstructed. */
final class SvcGroupPersistence {
    static boolean isAvailable() {
        try {
            Class<?> internal = Class.forName("de.maxhenkel.voicechat.voice.server.Group");
            Class<?> wrapper = Class.forName("de.maxhenkel.voicechat.plugins.impl.GroupImpl");
            return PersistentGroupAccessor.class.isAssignableFrom(internal)
                    && wrapper.getMethod("getGroup").getReturnType() == internal;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return false;
        }
    }

    static boolean promote(Group group) {
        try {
            Object internal = group.getClass().getMethod("getGroup").invoke(group);
            if (internal instanceof PersistentGroupAccessor accessor) {
                accessor.svcdvclink$setPersistent(true);
                return group.isPersistent();
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            // Do not print third-party messages or private group metadata.
        }
        System.err.println("[SVC-DVC-Link] Cannot retain SVC group: persistence adapter unavailable for this SVC version.");
        return false;
    }

    private SvcGroupPersistence() {}
}
