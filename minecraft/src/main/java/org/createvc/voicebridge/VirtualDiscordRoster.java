package org.createvc.voicebridge;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Plans client-only SVC entries. Never adds virtual users to Minecraft's player list or server SVC state. */
final class VirtualDiscordRoster {
    record Entry(UUID id, UUID groupId, String name) {}
    record Update(UUID recipient, List<Entry> upserts, List<UUID> removals, Map<UUID, Entry> after) {}
    private final Map<UUID, Map<UUID, Entry>> sent = new HashMap<>();
    private final Set<UUID> resync = new HashSet<>();

    static UUID memberId(UUID groupId, String discordId) {
        // Keep the original UUID namespace so upgrades preserve individual SVC volume settings.
        return UUID.nameUUIDFromBytes(("svcdvclink:discord-member:" + groupId + ":" + discordId)
                .getBytes(StandardCharsets.UTF_8));
    }

    List<Update> changes(Map<UUID, UUID> membership,
                         Map<UUID, List<DiscordPresenceTracker.Participant>> participants,
                         Set<UUID> realPlayerIds) {
        Set<UUID> recipients = new HashSet<>(sent.keySet());
        recipients.addAll(membership.keySet());
        List<Update> updates = new ArrayList<>();
        for (UUID recipient : recipients) {
            UUID groupId = membership.get(recipient);
            Map<UUID, Entry> next = new HashMap<>();
            if (groupId != null) {
                for (var person : participants.getOrDefault(groupId, List.of())) {
                    UUID id = memberId(groupId, person.id());
                    String label = person.id().startsWith("fluxer:") ? "[Fluxer] " : "[Discord] ";
                    if (!realPlayerIds.contains(id)) next.put(id, new Entry(id, groupId, label + person.name()));
                }
            }
            var previous = sent.getOrDefault(recipient, Map.of());
            var removed = previous.keySet().stream().filter(id -> !next.containsKey(id)).sorted().toList();
            var added = next.values().stream()
                    .filter(entry -> resync.contains(recipient) || !entry.equals(previous.get(entry.id())))
                    .sorted(Comparator.comparing(Entry::id)).toList();
            if (!removed.isEmpty() || !added.isEmpty() || resync.contains(recipient)) {
                updates.add(new Update(recipient, added, removed, Map.copyOf(next)));
            }
        }
        return List.copyOf(updates);
    }

    // Commit only after successful delivery; failed removals must be retried, not forgotten.
    void commit(Update update) {
        if (update.after().isEmpty()) sent.remove(update.recipient());
        else sent.put(update.recipient(), update.after());
        resync.remove(update.recipient());
    }

    void invalidate(UUID recipient) { resync.add(recipient); }
    void forget(UUID recipient) { sent.remove(recipient); resync.remove(recipient); }
    void clear() { sent.clear(); resync.clear(); }
}
