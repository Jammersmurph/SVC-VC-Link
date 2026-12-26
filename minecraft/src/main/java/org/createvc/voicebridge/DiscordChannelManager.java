package org.createvc.voicebridge;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Creates Discord voice channels for SVC groups, with explicit staff-only access for protected groups.
 * Bot member resolution is performed through Discord REST rather than relying on
 * the local member cache (which is not guaranteed to be populated).
 */
public final class DiscordChannelManager {
    private DiscordChannelManager() {}

    /** Bridge bots do not keep an otherwise empty call alive. */
    static boolean hasHumanParticipants(VoiceChannel channel) {
        return channel != null && channel.getMembers().stream().anyMatch(member -> !member.getUser().isBot());
    }

    public static void createPrivateGroupChannel(
            Guild guild, String categoryId, UUID groupId, String groupName, Collection<String> linkedDiscordUserIds,
            boolean passwordProtected, Collection<String> privateRoleIds,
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
                    try {
                        var overrides = accessPlan(guild, categoryId, passwordProtected, privateRoleIds, userIds);
                        // Apply the complete policy in the creation request: never expose a protected channel first.
                        var action = guild.createVoiceChannel(BridgeDisplayNames.channelName(groupName, groupId))
                                .setParent(category).clearPermissionOverrides();
                        for (var override : overrides) {
                            if (override.role()) action = action.addRolePermissionOverride(override.id(), override.allow(), override.deny());
                            else action = action.addMemberPermissionOverride(override.id(), override.allow(), override.deny());
                        }
                        action.queue(onCreated, onFailure);
                    } catch (RuntimeException exception) { onFailure.accept(exception); }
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
     * Rebuild the access policy only on channels already owned by this mod.
     * Replacing the full policy removes stale staff, human and bot access together.
     */
    public static void synchronizePrivateGroupMembers(Guild guild, String channelId, String channelName,
                                                       Collection<String> desiredIds,
                                                       String categoryId, boolean passwordProtected, Collection<String> privateRoleIds,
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
            try {
                var overrides = accessPlan(guild, categoryId, passwordProtected, privateRoleIds, desired);
                var manager = channel.getManager();
                if (!channelName.equals(channel.getName())) manager = manager.setName(channelName);
                Set<Long> wanted = new HashSet<>();
                overrides.forEach(override -> wanted.add(override.id()));
                for (var existing : channel.getPermissionOverrides()) {
                    if (!wanted.contains(existing.getIdLong())) manager = manager.removePermissionOverride(existing.getIdLong());
                }
                for (var override : overrides) {
                    if (override.role()) manager = manager.putRolePermissionOverride(override.id(), override.allow(), override.deny());
                    else manager = manager.putMemberPermissionOverride(override.id(), override.allow(), override.deny());
                }
                manager.queue(ignoredUpdate -> onUpdated.run(), onFailure);
            } catch (RuntimeException exception) { onFailure.accept(exception); }
        });
    }

    static List<GroupChannelAccess.Override> accessPlan(Guild guild, String categoryId, boolean passwordProtected,
                                                       Collection<String> roles, Collection<String> bots) {
        var category = guild.getCategoryById(categoryId);
        if (category == null) throw new IllegalStateException("Configured category is unavailable");
        Collection<String> validRoles = roles;
        if (passwordProtected) {
            validRoles = roles.stream().filter(id -> {
                boolean valid = !id.equals(guild.getPublicRole().getId()) && guild.getRoleById(id) != null;
                if (!valid) System.err.println("[SVC-DVC-Link] Private-group role " + id
                        + " is unavailable or @everyone; access was not granted to that role.");
                return valid;
            }).toList();
        }
        var inherited = category.getPermissionOverrides().stream().map(override -> new GroupChannelAccess.Override(
                override.getIdLong(), override.isRoleOverride(), override.getAllowedRaw(), override.getDeniedRaw())).toList();
        return GroupChannelAccess.plan(passwordProtected, guild.getPublicRole().getIdLong(), inherited, validRoles, bots);
    }

}
