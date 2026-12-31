package org.createvc.voicebridge;

import java.util.*;

/** Group-scoped human presence, with short-lived speaking indicators and no Discord REST calls. */
public final class DiscordPresenceTracker {
    enum Platform {
        DISCORD("discord", "Discord"), FLUXER("fluxer", "Fluxer");
        final String key, label;
        Platform(String key, String label) { this.key = key; this.label = label; }
        List<Participant> select(List<Participant> people) {
            return people.stream().filter(p -> p.platform() == this).toList();
        }
    }

    public record Participant(String id, String name) {
        Platform platform() { return id.startsWith("fluxer:") ? Platform.FLUXER : Platform.DISCORD; }
        public Participant {
            if (id == null || !id.matches("[0-9]{17,20}|fluxer:[1-9][0-9]{0,18}")) throw new IllegalArgumentException("Invalid voice user ID");
            StringBuilder clean = new StringBuilder();
            if (name != null) name.codePoints()
                    .filter(c -> c != '\u00a7' && !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT)
                    .limit(32).forEach(clean::appendCodePoint);
            name = clean.toString().strip();
            if (name.isEmpty()) name = id.startsWith("fluxer:") ? "Fluxer user" : "Discord user";
        }
    }

    public record Change(UUID groupId, List<Participant> joined, List<Participant> left) {}
    private static final long SPEAKING_NANOS = 1_000_000_000L;
    private static final Comparator<Participant> ORDER = Comparator.comparing(Participant::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Participant::id);
    private final Map<UUID, Map<String, Participant>> groups = new HashMap<>();
    private final Map<UUID, Map<String, Long>> speaking = new HashMap<>();

    public synchronized List<Change> update(Map<UUID, List<Participant>> current) {
        Set<UUID> ids = new HashSet<>(groups.keySet());
        ids.addAll(current.keySet());
        List<Change> changes = new ArrayList<>();
        for (UUID groupId : ids) {
            Map<String, Participant> previous = groups.getOrDefault(groupId, Map.of());
            Map<String, Participant> next = new HashMap<>();
            current.getOrDefault(groupId, List.of()).forEach(person -> next.put(person.id(), person));
            List<Participant> joined = next.values().stream().filter(p -> !previous.containsKey(p.id())).sorted(ORDER).toList();
            List<Participant> left = previous.values().stream().filter(p -> !next.containsKey(p.id())).sorted(ORDER).toList();
            if (!joined.isEmpty() || !left.isEmpty()) changes.add(new Change(groupId, joined, left));
            if (next.isEmpty()) { groups.remove(groupId); speaking.remove(groupId); }
            else {
                groups.put(groupId, Map.copyOf(next));
                Map<String, Long> activity = speaking.get(groupId);
                if (activity != null) activity.keySet().retainAll(next.keySet());
            }
        }
        return List.copyOf(changes);
    }

    public synchronized void markSpeaking(UUID groupId, String userId, long nowNanos) {
        if (!groups.getOrDefault(groupId, Map.of()).containsKey(userId)) return;
        speaking.computeIfAbsent(groupId, ignored -> new HashMap<>()).put(userId, nowNanos);
    }

    public synchronized List<Participant> participants(UUID groupId) {
        return groups.getOrDefault(groupId, Map.of()).values().stream().sorted(ORDER).toList();
    }

    public synchronized Map<UUID, List<Participant>> snapshot() {
        Map<UUID, List<Participant>> snapshot = new HashMap<>();
        groups.keySet().forEach(id -> snapshot.put(id, participants(id)));
        return Map.copyOf(snapshot);
    }

    public synchronized List<Participant> speakers(UUID groupId, long nowNanos) {
        var activity = speaking.getOrDefault(groupId, Map.of());
        return participants(groupId).stream().filter(person -> {
            Long last = activity.get(person.id());
            return last != null && nowNanos - last >= 0 && nowNanos - last <= SPEAKING_NANOS;
        }).toList();
    }

    public static String names(List<Participant> people, int limit) {
        String names = String.join(", ", people.stream().limit(limit).map(Participant::name).toList());
        return names + (people.size() > limit ? " (+" + (people.size() - limit) + " more)" : "");
    }

    public synchronized void clear() { groups.clear(); speaking.clear(); }
}
