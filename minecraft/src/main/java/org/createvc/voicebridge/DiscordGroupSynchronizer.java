package org.createvc.voicebridge;

import net.dv8tion.jda.api.entities.Guild;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reconciles active Minecraft SVC groups against Discord bot identities.
 * No human account linking or persisted member lists are needed: desired
 * channel access is derived from the live player -> group -> bot-slot snapshot.
 */
public final class DiscordGroupSynchronizer {
    public record Result(int created, int deleted, int updated, int skipped, int failed) {}
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private DiscordGroupSynchronizer() {}

    public static void synchronize(Guild guild, DiscordTokenConfig.Data config,
                                   GroupIdentityCoordinator.Snapshot identities,
                                   Map<UUID, String> groupNames,
                                   List<String> allBotUserIds,
                                   java.util.function.Consumer<Result> completion) {
        if (guild == null) throw new IllegalStateException("No ready bot can access the configured Discord guild");
        if (config.categoryId == null || config.categoryId.isBlank()
                || guild.getCategoryById(config.categoryId) == null) {
            throw new IllegalStateException("Set a valid categoryId belonging to the configured Discord guild");
        }
        if (!RUNNING.compareAndSet(false, true)) {
            throw new IllegalStateException("A Discord group synchronization is already running");
        }

        Map<String, String> mappings = new HashMap<>(config.channelMappings);
        List<String> managedBotIds = new ArrayList<>(allBotUserIds.stream()
                .filter(id -> id != null && id.matches("[0-9]{17,20}")).distinct().toList());
        String coordinatorId = guild.getSelfMember().getId();
        if (!managedBotIds.contains(coordinatorId)) managedBotIds.add(coordinatorId);
        Map<UUID, List<String>> botsByGroup = new HashMap<>();
        for (GroupIdentityCoordinator.Assignment assignment : identities.assignments()) {
            if (assignment.slot() >= 0 && assignment.slot() < allBotUserIds.size()) {
                String botId = allBotUserIds.get(assignment.slot());
                if (botId != null && botId.matches("[0-9]{17,20}")) {
                    botsByGroup.computeIfAbsent(assignment.groupId(), ignored -> new ArrayList<>()).add(botId);
                }
            }
        }

        AtomicInteger created = new AtomicInteger(), deleted = new AtomicInteger();
        AtomicInteger updated = new AtomicInteger(), skipped = new AtomicInteger(), failed = new AtomicInteger();
        AtomicInteger pending = new AtomicInteger(1);
        Runnable finishOne = () -> {
            if (pending.decrementAndGet() == 0) {
                try {
                    if (completion != null) completion.accept(new Result(created.get(), deleted.get(),
                            updated.get(), skipped.get(), failed.get()));
                } finally { RUNNING.set(false); }
            }
        };

        // Only remove channels recorded in our ownership map.
        for (String groupKey : new ArrayList<>(mappings.keySet())) {
            UUID groupId;
            try { groupId = UUID.fromString(groupKey); }
            catch (IllegalArgumentException invalid) { failed.incrementAndGet(); continue; }
            if (botsByGroup.containsKey(groupId)) continue;
            String channelId = mappings.get(groupKey);
            if (DiscordChannelManager.hasHumanParticipants(guild.getVoiceChannelById(channelId))) {
                skipped.incrementAndGet();
                continue;
            }
            pending.incrementAndGet();
            DiscordChannelManager.deleteMappedChannel(guild, channelId, ignored -> {
                synchronized (mappings) {
                    mappings.remove(groupKey);
                    if (!persist(mappings, failed)) mappings.put(groupKey, channelId);
                }
                deleted.incrementAndGet();
                finishOne.run();
            }, error -> { failed.incrementAndGet(); finishOne.run(); });
        }

        for (Map.Entry<UUID, List<String>> entry : botsByGroup.entrySet()) {
            String groupKey = entry.getKey().toString();
            List<String> desiredBotIds = new ArrayList<>(entry.getValue().stream().distinct().toList());
            if (!desiredBotIds.contains(coordinatorId)) desiredBotIds.add(coordinatorId);
            if (desiredBotIds.isEmpty()) { skipped.incrementAndGet(); continue; }
            String existingChannelId = mappings.get(groupKey);
            if (existingChannelId != null) {
                // All configured bot identities are the complete set of overrides this mod manages.
                pending.incrementAndGet();
                DiscordChannelManager.synchronizePrivateGroupMembers(guild, existingChannelId,
                        BridgeDisplayNames.channelName(groupNames.get(entry.getKey()), entry.getKey()),
                        managedBotIds, desiredBotIds, () -> {
                            updated.incrementAndGet();
                            finishOne.run();
                        }, error -> { failed.incrementAndGet(); finishOne.run(); });
                continue;
            }
            pending.incrementAndGet();
            DiscordChannelManager.createPrivateGroupChannel(guild, config.categoryId, entry.getKey(),
                    groupNames.get(entry.getKey()),
                    desiredBotIds, channel -> {
                        synchronized (mappings) {
                            mappings.put(groupKey, channel.getId());
                            if (!persist(mappings, failed)) {
                                mappings.remove(groupKey);
                                DiscordChannelManager.deleteMappedChannel(guild, channel.getId(), ignored -> {}, error -> {});
                                finishOne.run();
                                return;
                            }
                        }
                        created.incrementAndGet();
                        finishOne.run();
                    }, error -> { failed.incrementAndGet(); finishOne.run(); });
        }
        finishOne.run();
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
