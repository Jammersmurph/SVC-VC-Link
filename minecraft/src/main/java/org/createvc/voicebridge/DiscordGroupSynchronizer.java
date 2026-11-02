package org.createvc.voicebridge;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Explicit, administrator-triggered group/channel reconciliation.
 * A single coordinator bot owns channels; player bot identities remain separate.
 */
public final class DiscordGroupSynchronizer {
    public record Result(int created, int deleted, int skipped, int failed) {}
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private DiscordGroupSynchronizer() {}

    public static void synchronize(Guild guild, DiscordTokenConfig.Data config,
                                   Map<UUID, UUID> playerGroups,
                                   java.util.function.Consumer<Result> completion) {
        if (guild == null) throw new IllegalStateException("No ready bot can access the configured Discord guild");
        if (config.categoryId == null || config.categoryId.isBlank()) {
            throw new IllegalStateException("Set categoryId in svcdvclink-discord.json before synchronizing groups");
        }
        if (guild.getCategoryById(config.categoryId) == null) {
            throw new IllegalStateException("Configured categoryId does not identify a category in the selected Discord guild");
        }
        if (!RUNNING.compareAndSet(false, true)) {
            throw new IllegalStateException("A Discord group synchronization is already running");
        }
        Map<String, String> mappings = new HashMap<>(config.channelMappings);
        Map<String, List<String>> channelMembers = new HashMap<>(config.channelMembers);
        Map<UUID, List<String>> linkedByGroup = new HashMap<>();
        for (Map.Entry<UUID, UUID> member : playerGroups.entrySet()) {
            String discordId = config.playerLinks.get(member.getKey().toString());
            if (discordId != null) linkedByGroup.computeIfAbsent(member.getValue(), ignored -> new ArrayList<>()).add(discordId);
        }

        AtomicInteger created = new AtomicInteger(), deleted = new AtomicInteger();
        AtomicInteger skipped = new AtomicInteger(), failed = new AtomicInteger();
        AtomicInteger pending = new AtomicInteger(1);
        Runnable finishIfDone = () -> {
            if (pending.decrementAndGet() == 0) {
                try {
                    if (completion != null) completion.accept(new Result(created.get(), deleted.get(), skipped.get(), failed.get()));
                } finally {
                    RUNNING.set(false);
                }
            }
        };

        // Remove only mappings owned by this mod whose SVC group is no longer active.
        for (String groupKey : new ArrayList<>(mappings.keySet())) {
            UUID groupId;
            try { groupId = UUID.fromString(groupKey); }
            catch (IllegalArgumentException invalid) { failed.incrementAndGet(); continue; }
            if (linkedByGroup.containsKey(groupId)) {
                continue;
            }
            String channelId = mappings.get(groupKey);
            pending.incrementAndGet();
            DiscordChannelManager.deleteMappedChannel(guild, channelId, ignored -> {
                synchronized (mappings) {
                    String removedChannel = mappings.remove(groupKey);
                    channelMembers.remove(removedChannel);
                    persist(mappings, channelMembers, failed);
                }
                deleted.incrementAndGet();
                finishIfDone.run();
            }, error -> { failed.incrementAndGet(); finishIfDone.run(); });
        }

        for (Map.Entry<UUID, List<String>> entry : linkedByGroup.entrySet()) {
            UUID groupId = entry.getKey();
            String key = groupId.toString();
            List<String> users = entry.getValue().stream().distinct().toList();
            if (users.isEmpty()) { skipped.incrementAndGet(); continue; }
            if (mappings.containsKey(key)) {
                String channelId = mappings.get(key);
                List<String> previous = channelMembers.getOrDefault(channelId, List.of());
                pending.incrementAndGet();
                DiscordChannelManager.synchronizePrivateGroupMembers(guild, channelId, previous, users, () -> {
                    synchronized (mappings) {
                        channelMembers.put(channelId, users);
                        persist(mappings, channelMembers, failed);
                    }
                    finishIfDone.run();
                }, error -> { failed.incrementAndGet(); finishIfDone.run(); });
                continue;
            }
            pending.incrementAndGet();
            DiscordChannelManager.createPrivateGroupChannel(guild, config.categoryId, groupId, users, channel -> {
                synchronized (mappings) {
                    mappings.put(key, channel.getId());
                    channelMembers.put(channel.getId(), users);
                    if (!persist(mappings, channelMembers, failed)) {
                        mappings.remove(key);
                        channelMembers.remove(channel.getId());
                        DiscordChannelManager.deleteMappedChannel(guild, channel.getId(), ignored -> {}, error -> {});
                        finishIfDone.run();
                        return;
                    }
                }
                created.incrementAndGet();
                finishIfDone.run();
            }, error -> { failed.incrementAndGet(); finishIfDone.run(); });
        }
        finishIfDone.run();
    }

    private static boolean persist(Map<String, String> mappings, Map<String, List<String>> members, AtomicInteger failed) {
        try {
            DiscordTokenConfig.saveChannelState(Map.copyOf(mappings), Map.copyOf(members));
            return true;
        } catch (IOException exception) {
            failed.incrementAndGet();
            return false;
        }
    }
}
