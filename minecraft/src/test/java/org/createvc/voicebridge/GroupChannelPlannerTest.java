package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GroupChannelPlannerTest {
    @Test
    void plansCreationRetentionAndRemovalWithoutMutatingUntilConfirmed() {
        GroupChannelPlanner planner = new GroupChannelPlanner();
        UUID groupA = UUID.fromString("00000000-0000-0000-0000-00000000000a");
        UUID groupB = UUID.fromString("00000000-0000-0000-0000-00000000000b");
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        var first = planner.plan(Map.of(playerA, groupA, playerB, groupB));
        assertEquals(2, first.create().size());
        assertTrue(first.remove().isEmpty());
        assertEquals(0, planner.provisionedCount());

        planner.markCreated(groupA);
        var second = planner.plan(Map.of(playerA, groupA, playerB, groupB));
        assertEquals(java.util.List.of(groupB), second.create());
        assertEquals(java.util.Set.of(groupA), second.retain());

        var third = planner.plan(Map.of(playerB, groupB));
        assertEquals(java.util.List.of(groupA), third.remove());
        planner.markRemoved(groupA);
        assertEquals(0, planner.plan(Map.of(playerB, groupB)).remove().size());
    }

    @Test
    void emptyMembershipSchedulesEveryOwnedChannelForRemoval() {
        GroupChannelPlanner planner = new GroupChannelPlanner();
        UUID group = UUID.randomUUID();
        planner.markCreated(group);
        var plan = planner.plan(Map.of());
        assertEquals(java.util.List.of(group), plan.remove());
        assertTrue(plan.create().isEmpty());
    }
}
