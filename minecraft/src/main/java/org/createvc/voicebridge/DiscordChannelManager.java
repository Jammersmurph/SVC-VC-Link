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
import java.util.Map;
import java.util.function.Consumer;

/**
 * Creates Discord voice channels for SVC groups. Human access inherits from the configured category; bot access is managed here.
 * Bot member resolution is performed through Discord REST rather than relying on
 * the local member cache (which is not guaranteed to be populated).
 */
public final class DiscordChannelManager {
    private static final EnumSet<Permission> MEMBER_ALLOW = EnumSet.of(
            Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK);

    private DiscordChannelManager() {}

    /** Bridge bots do not keep an otherwise empty call alive. */
    static boolean hasHumanParticipants(VoiceChannel channel) {
        return channel != null && channel.getMembers().stream().anyMatch(member -> !member.getUser().isBot());
    }

    public static void createPrivateGroupChannel(
            Guild guild, String categoryId, UUID groupId, String groupName, Collection<String> linkedDiscordUserIds,
            Consumer<VoiceChannel> onCreated, Consumer<Throwable> onFailure) {
        if (guild == null || groupId == null || onCreated == null || onFailure == null) {
            throw new IllegalArgumentException("Guild, group ID and callbacks are required");
        }
        if (categoryId == null || !categoryId.matches("[0-9]{17,20}")) {
            onFailure.accept(new IllegalArgumentException("A valid Discord category ID is required"));
            return;
        }
        var category = guild.getCategoryById(categoryId);
        if (category == null) {
            onFailure.accept(new IllegalStateException("Configured Discord category was not found in the selected guild"));
            return;
        }
        Set<String> userIds = new HashSet<>(linkedDiscordUserIds == null ? Set.of() : linkedDiscordUserIds);
        userIds.removeIf(id -> id == null || !id.matches("[0-9]{17,20}"));
        if (userIds.isEmpty()) {
            onFailure.accept(new IllegalStateException("No assigned Discord bot identities; refusing to create an unmanageable group channel"));
            return;
        }
        if (!guild.getSelfMember().hasPermission(Permission.MANAGE_CHANNEL, Permission.MANAGE_PERMISSIONS, Permission.VIEW_CHANNEL)) {
            onFailure.accept(new IllegalStateException("Discord bot requires Manage Channels, Manage Permissions and View Channels"));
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
                    var action = guild.createVoiceChannel(BridgeDisplayNames.channelName(groupName, groupId)).setParent(category);
                    // Human access inherits from the configured category; bot access is explicit.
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

    /**
     * Reconcile only explicit member overrides on a channel already owned by this mod.
     * The previous member-ID list comes from the local ownership file, not a Discord cache.
     */
    public static void synchronizePrivateGroupMembers(Guild guild, String channelId, String channelName,
                                                       Collection<String> previousIds,
                                                       Collection<String> desiredIds,
                                                       Runnable onUpdated, Consumer<Throwable> onFailure) {
        if (guild == null || channelId == null || !channelId.matches("[0-9]{17,20}")) {
            throw new IllegalArgumentException("Guild and valid mapped channel ID are required");
        }
        VoiceChannel channel = guild.getVoiceChannelById(channelId);
        if (channel == null) { onFailure.accept(new IllegalStateException("Mapped Discord channel no longer exists")); return; }
        if (!guild.getSelfMember().hasPermission(channel, Permission.MANAGE_CHANNEL, Permission.MANAGE_PERMISSIONS)) {
            onFailure.accept(new IllegalStateException("Discord bot requires Manage Channels and Manage Permissions"));
            return;
        }
        Set<String> previous = new HashSet<>(previousIds == null ? Set.of() : previousIds);
        Set<String> desired = new HashSet<>(desiredIds == null ? Set.of() : desiredIds);
        desired.removeIf(id -> id == null || !id.matches("[0-9]{17,20}"));
        if (desired.isEmpty()) {
            onFailure.accept(new IllegalStateException("Refusing to leave an owned group channel with no linked members"));
            return;
        }
        List<CompletableFuture<Member>> lookups = desired.stream()
                .map(id -> guild.retrieveMemberById(id).submit()).toList();
        CompletableFuture.allOf(lookups.toArray(CompletableFuture[]::new)).whenComplete((ignored, lookupError) -> {
            if (lookupError != null) {
                onFailure.accept(new IllegalStateException("Unable to resolve all desired channel members; permissions unchanged.", lookupError));
                return;
            }
            var manager = channel.getManager()
                    // Remove legacy @everyone overrides so human access inherits from the configured category.
                    .removePermissionOverride(guild.getPublicRole());
            if (!channelName.equals(channel.getName())) manager = manager.setName(channelName);
            for (String removedId : previous) {
                if (!desired.contains(removedId)) manager = manager.removePermissionOverride(Long.parseLong(removedId));
            }
            for (Member member : lookups.stream().map(CompletableFuture::join).toList()) {
                manager = manager.putMemberPermissionOverride(member.getIdLong(), MEMBER_ALLOW, Set.of());
            }
            manager.queue(ignoredUpdate -> onUpdated.run(), onFailure);
        });
    }

}
