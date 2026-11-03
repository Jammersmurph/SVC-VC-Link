package org.createvc.voicebridge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure-Java reconciliation of SVC group membership to leased Discord identity slots.
 * Does not perform Discord calls or disclose private group metadata.
 */
public final class GroupIdentityCoordinator {
    public record Assignment(UUID playerId, UUID groupId, int slot) {}
    public record Snapshot(List<Assignment> assignments, int unassignedPlayers, int groupCount) {}

    private final IdentityPool pool;

    public GroupIdentityCoordinator(int capacity) {
        pool = new IdentityPool(capacity);
    }

    public synchronized Snapshot reconcile(Map<UUID, UUID> playerGroups) {
        // Deterministic ordering avoids slot churn when the source map iteration order changes.
        List<UUID> players = new ArrayList<>(playerGroups.keySet());
        players.sort(Comparator.naturalOrder());
        pool.reconcile(new HashSet<>(players));
        List<Assignment> assignments = new ArrayList<>();
        Set<UUID> groups = new HashSet<>();
        int overflow = 0;
        for (UUID player : players) {
            UUID group = playerGroups.get(player);
            if (group == null) continue;
            groups.add(group);
            Integer slot = pool.assign(player);
            if (slot == null) overflow++;
            else assignments.add(new Assignment(player, group, slot));
        }
        return new Snapshot(List.copyOf(assignments), overflow, groups.size());
    }

    public synchronized void clear() {
        pool.clear();
    }
}
