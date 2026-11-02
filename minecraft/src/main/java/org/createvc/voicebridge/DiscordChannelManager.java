package org.createvc.voicebridge;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;

import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Creates private Discord voice channels for SVC groups.
 *
 * The channel is denied to @everyone at creation time. Only explicitly linked
 * Discord members are granted visibility and voice-connect permissions.
 * No channel is created when there are no linked members.
 */
public final class DiscordChannelManager {
    private static final EnumSet<Permission> MEMBER_ALLOW = EnumSet.of(
            Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK);
    private static final EnumSet<Permission> EVERYONE_DENY = EnumSet.of(
            Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT);

    private DiscordChannelManager() {}

    public static void createPrivateGroupChannel(
            Guild guild,
            UUID groupId,
            Collection<String> linkedDiscordUserIds,
            Consumer<VoiceChannel> onCreated,
            Consumer<Throwable> onFailure) {
        if (guild == null || groupId == null || onCreated == null || onFailure == null) {
            throw new IllegalArgumentException("Guild, group ID and callbacks are required");
        }
        Set<String> userIds = new HashSet<>(linkedDiscordUserIds == null ? Set.of() : linkedDiscordUserIds);
        userIds.removeIf(id -> id == null || !id.matches("[0-9]{17,20}"));
        if (userIds.isEmpty()) {
            onFailure.accept(new IllegalStateException("No linked Discord members; refusing to create an inaccessible group channel"));
            return;
        }
        if (!guild.getSelfMember().hasPermission(Permission.MANAGE_CHANNEL, Permission.VIEW_CHANNEL)) {
            onFailure.accept(new IllegalStateException("Discord bot requires Manage Channels and View Channels"));
            return;
        }

        Role everyone = guild.getPublicRole();
        var action = guild.createVoiceChannel(channelName(groupId))
                // Privacy is applied in the create request, not in a later edit.
                .addPermissionOverride(everyone, Set.of(), EVERYONE_DENY);

        for (String userId : userIds) {
            Member member = guild.getMemberById(userId);
            if (member == null) {
                onFailure.accept(new IllegalStateException("A linked Discord member is not present in the configured guild"));
                return;
            }
            action = action.addPermissionOverride(member, MEMBER_ALLOW, Set.of());
        }

        action.queue(onCreated, onFailure);
    }

    /** Delete only a channel ID already recorded in the local SVC-to-Discord mapping. */
    public static void deleteMappedChannel(Guild guild, String channelId,
                                           Consumer<Void> onDeleted, Consumer<Throwable> onFailure) {
        if (guild == null || channelId == null || !channelId.matches("[0-9]{17,20}")) {
            throw new IllegalArgumentException("Guild and valid mapped channel ID are required");
        }
        VoiceChannel channel = guild.getVoiceChannelById(channelId);
        if (channel == null) {
            onDeleted.accept(null);
            return;
        }
        if (!guild.getSelfMember().hasPermission(channel, Permission.MANAGE_CHANNEL)) {
            onFailure.accept(new IllegalStateException("Discord bot lacks Manage Channels permission for mapped channel"));
            return;
        }
        channel.delete().queue(ignored -> onDeleted.accept(null), onFailure);
    }

    /** Avoid exposing SVC group names, which may contain private or identifying information. */
    private static String channelName(UUID groupId) {
        return "svc-group-" + groupId.toString().substring(0, 8);
    }
}
