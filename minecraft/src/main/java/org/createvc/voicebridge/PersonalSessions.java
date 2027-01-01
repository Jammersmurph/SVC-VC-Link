package org.createvc.voicebridge;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.createvc.voicebridge.DiscordPresenceTracker.Platform;

/** Personal rooms share the existing identity pool but never become SVC groups. */
final class PersonalSessions {
    private final Map<UUID,PersonalSession> active = new ConcurrentHashMap<>();

    Collection<PersonalSession> all() { return List.copyOf(active.values()); }
    PersonalSession get(UUID player) { return active.get(player); }
    void add(PersonalSession session) { active.put(session.player, session); }
    void stop(PersonalSession session) {
        if (active.remove(session.player, session)) session.close();
    }
    void clear(Platform platform) {
        for (var s : all()) if (platform == null || s.platform == platform) stop(s);
    }
    PersonalSession room(UUID id) {
        for (var session : active.values()) if (session.room.equals(id)) return session;
        return null;
    }

    Map<UUID, UUID> members(Platform platform) {
        var members = new HashMap<>(VoicechatIntegration.snapshot());
        for (var session : active.values()) {
            if (session.platform == platform) members.put(session.player, session.room);
            else members.remove(session.player);
        }
        return members;
    }

    Map<UUID, VoicechatIntegration.GroupInfo> groups(Platform platform) {
        var groups = new HashMap<>(VoicechatIntegration.groupSnapshot());
        for (var s : active.values()) if (s.platform == platform)
            groups.put(s.room, new VoicechatIntegration.GroupInfo(s.room, s.name, true, true, false, "PERSONAL", s.account));
        return groups;
    }
}
