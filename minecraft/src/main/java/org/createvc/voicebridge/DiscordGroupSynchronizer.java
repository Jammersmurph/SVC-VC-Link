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
        if (!RUNNING.compareAndSet(false, true)) {
            throw new IllegalStateException("A Discord group synchronization is already running");
        }
        Map<String, String> mappings = new HashMap<>(config.channelMappings);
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
                    mappings.remove(groupKey);
                    persist(mappings, failed);
                }
                deleted.incrementAndGet();
                finishIfDone.run();
            }, error -> { failed.incrementAndGet(); finishIfDone.run(); });
        }

        for (Map.Entry<UUID, List<String>> entry : linkedByGroup.entrySet()) {
            UUID groupId = entry.getKey();
            String key = groupId.toString();
            if (mappings.containsKey(key)) continue;
            List<String> users = entry.getValue().stream().distinct().toList();
            if (users.isEmpty()) { skipped.incrementAndGet(); continue; }
            pending.incrementAndGet();
            DiscordChannelManager.createPrivateGroupChannel(guild, groupId, users, channel -> {
                synchronized (mappings) {
                    mappings.put(key, channel.getId());
                    if (!persist(mappings, failed)) {
                        mappings.remove(key);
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

    private static boolean persist(Map<String, String> mappings, AtomicInteger failed) {
        try {
            DiscordTokenConfig.saveChannelMappings(Map.copyOf(mappings));
            return true;
        } catch (IOException exception) {
            failed.incrementAndGet();
            return false;
        }
    }
}
