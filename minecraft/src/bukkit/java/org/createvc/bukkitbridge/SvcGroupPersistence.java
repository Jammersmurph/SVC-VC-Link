package org.createvc.bukkitbridge;

import de.maxhenkel.voicechat.api.Group;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Bukkit has no Mixin loader. Only touch SVC 2.6's persistence flag, never the group password. */
final class SvcGroupPersistence {
    private record Access(Method unwrap, Field persistent) {}
    private static final Access ACCESS = resolve();

    private static Access resolve() {
        try {
            var type = Class.forName("de.maxhenkel.voicechat.voice.server.Group");
            var unwrap = Class.forName("de.maxhenkel.voicechat.plugins.impl.GroupImpl").getMethod("getGroup");
            var flag = type.getDeclaredField("persistent");
            if (unwrap.getReturnType() == type && flag.getType() == boolean.class && flag.trySetAccessible())
                return new Access(unwrap, flag);
        } catch (ReflectiveOperationException | RuntimeException ignored) {}
        return null;
    }

    static boolean isAvailable() { return ACCESS != null; }

    static boolean promote(Group group) {
        if (ACCESS == null) return false;
        try {
            ACCESS.persistent.setBoolean(ACCESS.unwrap.invoke(group), true);
            return group.isPersistent();
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return false;
        }
    }
}
