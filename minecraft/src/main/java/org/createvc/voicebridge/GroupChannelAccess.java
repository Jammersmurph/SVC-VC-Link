package org.createvc.voicebridge;

import net.dv8tion.jda.api.Permission;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Complete overwrite plan for a mod-owned channel. Never handles or stores passwords. */
final class GroupChannelAccess {
    record Override(long id, boolean role, long allow, long deny) {}
    static final long ACCESS = Permission.getRaw(Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK);
    static final long PRIVATE_DENY = Permission.getRaw(Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT);

    static List<Override> plan(boolean passwordProtected, long everyoneId, Collection<Override> categoryOverrides,
                               Collection<String> staffRoles, Collection<String> botIds) {
        Map<String, Override> result = new LinkedHashMap<>();
        if (passwordProtected) {
            // Do not copy category grants: a role/member allow would defeat the @everyone deny.
            result.put("role:" + everyoneId, new Override(everyoneId, true, 0, PRIVATE_DENY));
            for (String id : staffRoles) {
                long role = Long.parseLong(id);
                if (role == everyoneId) throw new IllegalArgumentException("@everyone cannot be a private-group role");
                result.put("role:" + role, new Override(role, true, ACCESS, 0));
            }
        } else {
            for (Override override : categoryOverrides) result.put(key(override), override);
        }
        for (String id : botIds) {
            long member = Long.parseLong(id);
            String key = "member:" + member;
            Override base = result.getOrDefault(key, new Override(member, false, 0, 0));
            result.put(key, new Override(member, false, base.allow() | ACCESS, base.deny() & ~ACCESS));
        }
        return List.copyOf(result.values());
    }

    private static String key(Override override) { return (override.role() ? "role:" : "member:") + override.id(); }
    private GroupChannelAccess() {}
}
