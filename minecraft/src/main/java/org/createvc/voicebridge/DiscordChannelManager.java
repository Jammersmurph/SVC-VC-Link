package org.createvc.voicebridge;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Creates private Discord voice channels for SVC groups.
 * Member resolution is performed through Discord REST rather than relying on
 * the bot's local member cache (which is not guaranteed to be populated).
 */
public final class DiscordChannelManager {
    private static final EnumSet<Permission> MEMBER_ALLOW = EnumSet.of(
            Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK);
    private static final EnumSet<Permission> EVERYONE_DENY = EnumSet.of(
            Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT);

    private DiscordChannelManager() {}

    public static void createPrivateGroupChannel(
            Guild guild, UUID groupId, Collection<String> linkedDiscordUserIds,
            Consumer<VoiceChannel> onCreated, Consumer<Throwable> onFailure) {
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

        List<CompletableFuture<Member>> lookups = userIds.stream()
                .map(id -> guild.retrieveMemberById(id).submit())
                .toList();
        CompletableFuture.allOf(lookups.toArray(CompletableFuture[]::new))
                .whenComplete((ignored, lookupError) -> {
                    if (lookupError != null) {
                        onFailure.accept(new IllegalStateException(
                                "Unable to resolve every linked Discord member; no channel was created.", lookupError));
                        return;
                    }
                    List<Member> members = lookups.stream().map(CompletableFuture::join).toList();
                    Role everyone = guild.getPublicRole();
                    var action = guild.createVoiceChannel(channelName(groupId))
                            // Privacy is applied in the create request, never in a follow-up edit.
                            .addPermissionOverride(everyone, Set.of(), EVERYONE_DENY);
                    for (Member member : members) {
                        action = action.addPermissionOverride(member, MEMBER_ALLOW, Set.of());
                    }
                    action.queue(onCreated, onFailure);
                });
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

    private static String channelName(UUID groupId) {
        return "svc-group-" + groupId.toString().substring(0, 8);
    }
}
