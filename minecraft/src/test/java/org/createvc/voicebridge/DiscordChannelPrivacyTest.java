package org.createvc.voicebridge;

import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.managers.channel.concrete.VoiceChannelManager;
import net.dv8tion.jda.api.requests.restaction.CacheRestAction;
import net.dv8tion.jda.api.requests.restaction.ChannelAction;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class DiscordChannelPrivacyTest {
    private static final String GUILD = "111111111111111111", STAFF = "222222222222222222";
    private static final String BOT = "333333333333333333", CATEGORY = "444444444444444444";
    private static final String OLD = "555555555555555555", CHANNEL = "666666666666666666";

    @Test void creationIncludesPrivatePolicyInTheOriginalRequestWithoutCopyingCategoryGrants() {
        List<GroupChannelAccess.Override> submitted = new ArrayList<>();
        boolean[] cleared = {false}, queued = {false};
        ChannelAction<?> action = proxy(ChannelAction.class, Map.of(
                "setParent", args -> FLUENT,
                "clearPermissionOverrides", args -> { cleared[0] = true; submitted.clear(); return FLUENT; },
                "addRolePermissionOverride", args -> { submitted.add(overwrite(args, true)); return FLUENT; },
                "addMemberPermissionOverride", args -> { submitted.add(overwrite(args, false)); return FLUENT; },
                "queue", args -> { queued[0] = true; assertTrue(cleared[0]); return null; }));
        Guild guild = guild(Map.of("createVoiceChannel", args -> action));
        DiscordChannelManager.createPrivateGroupChannel(guild, CATEGORY, UUID.randomUUID(), "Private", List.of(BOT),
                true, List.of(STAFF), ignored -> {}, error -> fail(error));
        assertTrue(queued[0]);
        assertEquals(GroupChannelAccess.plan(true, Long.parseLong(GUILD), List.of(), List.of(STAFF), List.of(BOT)), submitted);
    }

    @SuppressWarnings("unchecked")
    @Test void updatesRemoveStaleHumanAndRoleGrantsInOneRequestAndMissingRolesStayPrivate() {
        List<GroupChannelAccess.Override> submitted = new ArrayList<>();
        List<Long> removed = new ArrayList<>();
        boolean[] completed = {false};
        VoiceChannelManager manager = proxy(VoiceChannelManager.class, Map.of(
                "removePermissionOverride", args -> { removed.add((Long) args[0]); return FLUENT; },
                "putRolePermissionOverride", args -> { submitted.add(overwrite(args, true)); return FLUENT; },
                "putMemberPermissionOverride", args -> { submitted.add(overwrite(args, false)); return FLUENT; },
                "queue", args -> { ((Consumer<Object>) args[0]).accept(null); return null; }));
        VoiceChannel channel = proxy(VoiceChannel.class, Map.of(
                "getManager", args -> manager, "getName", args -> "Private",
                "getPermissionOverrides", args -> List.of(override(OLD, true), override("777777777777777777", false))));
        Guild guild = guild(Map.of("getVoiceChannelById", args -> channel, "getRoleById", args -> null));
        DiscordChannelManager.synchronizePrivateGroupMembers(guild, CHANNEL, "Private", List.of(BOT),
                CATEGORY, true, List.of(STAFF), () -> completed[0] = true, error -> fail(error));
        assertTrue(completed[0]);
        assertEquals(Set.of(Long.parseLong(OLD), 777777777777777777L), Set.copyOf(removed));
        assertEquals(GroupChannelAccess.plan(true, Long.parseLong(GUILD), List.of(), List.of(), List.of(BOT)), submitted);
    }

    private static Guild guild(Map<String, Function<Object[], Object>> extra) {
        Role everyone = proxy(Role.class, Map.of("getId", a -> GUILD, "getIdLong", a -> Long.parseLong(GUILD)));
        Role staff = proxy(Role.class, Map.of());
        SelfMember self = proxy(SelfMember.class, Map.of("hasPermission", a -> true));
        CacheRestAction<?> lookup = proxy(CacheRestAction.class, Map.of("submit", a -> CompletableFuture.completedFuture(self)));
        Category category = proxy(Category.class, Map.of("getPermissionOverrides", a -> List.of(override(OLD, true))));
        Map<String, Function<Object[], Object>> handlers = new HashMap<>(Map.of(
                "getCategoryById", a -> category, "getPublicRole", a -> everyone,
                "getRoleById", a -> staff, "getSelfMember", a -> self, "retrieveMemberById", a -> lookup));
        handlers.putAll(extra);
        return proxy(Guild.class, handlers);
    }

    private static PermissionOverride override(String id, boolean role) {
        return proxy(PermissionOverride.class, Map.of("getIdLong", a -> Long.parseLong(id),
                "isRoleOverride", a -> role, "getAllowedRaw", a -> GroupChannelAccess.ACCESS, "getDeniedRaw", a -> 0L));
    }

    private static GroupChannelAccess.Override overwrite(Object[] args, boolean role) {
        return new GroupChannelAccess.Override((Long) args[0], role, (Long) args[1], (Long) args[2]);
    }

    private static final Object FLUENT = new Object();
    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Map<String, Function<Object[], Object>> handlers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (object, method, args) -> {
            var handler = handlers.get(method.getName());
            if (handler == null) throw new AssertionError("Unexpected call: " + method.getName());
            Object result = handler.apply(args);
            return result == FLUENT ? object : result;
        });
    }
}
