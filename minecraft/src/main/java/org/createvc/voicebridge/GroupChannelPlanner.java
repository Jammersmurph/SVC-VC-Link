package org.createvc.voicebridge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Plans Discord voice-channel lifecycle from observed SVC groups.
 * Pure state logic: the Discord adapter must enforce private-group access
 * BEFORE publishing any newly created channel.
 */
public final class GroupChannelPlanner {
    public record Plan(List<UUID> create, List<UUID> remove, Set<UUID> retain) {}

    private final Set<UUID> provisioned = new HashSet<>();

    /**
     * Computes a diff without mutating state. Call markCreated/markRemoved only
     * after Discord confirms the operation, so failed requests can be retried.
     */
    public synchronized Plan plan(Map<UUID, UUID> playerGroups) {
        Set<UUID> desired = new HashSet<>(playerGroups.values());
        desired.remove(null);
        List<UUID> create = new ArrayList<>(desired);
        create.removeAll(provisioned);
        List<UUID> remove = new ArrayList<>(provisioned);
        remove.removeAll(desired);
        create.sort(Comparator.naturalOrder());
        remove.sort(Comparator.naturalOrder());
        Set<UUID> retain = new HashSet<>(provisioned);
        retain.retainAll(desired);
        return new Plan(List.copyOf(create), List.copyOf(remove), Set.copyOf(retain));
    }

    public synchronized void markCreated(UUID group) {
        provisioned.add(group);
    }

    public synchronized void markRemoved(UUID group) {
        provisioned.remove(group);
    }

    public synchronized int provisionedCount() {
        return provisioned.size();
    }

    public synchronized void clear() {
        provisioned.clear();
    }
}
