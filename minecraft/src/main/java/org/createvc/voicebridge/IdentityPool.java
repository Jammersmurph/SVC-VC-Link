package org.createvc.voicebridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-side slot leasing independent of Discord transport. */
public final class IdentityPool {
    private final int capacity;
    private final Map<UUID, Integer> assignments = new HashMap<>();

    public IdentityPool(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        this.capacity = capacity;
    }

    public synchronized Integer assign(UUID player) {
        Integer existing = assignments.get(player);
        if (existing != null) return existing;
        if (assignments.size() >= capacity) return null;
        Set<Integer> occupied = new HashSet<>(assignments.values());
        for (int slot = 0; slot < capacity; slot++) {
            if (!occupied.contains(slot)) {
                assignments.put(player, slot);
                return slot;
            }
        }
        return null;
    }

    public synchronized void release(UUID player) { assignments.remove(player); }

    public synchronized void reconcile(Set<UUID> present) {
        assignments.keySet().removeIf(uuid -> !present.contains(uuid));
    }

    public synchronized List<UUID> assignedPlayers() {
        return new ArrayList<>(assignments.keySet());
    }

    public synchronized void clear() { assignments.clear(); }
}
