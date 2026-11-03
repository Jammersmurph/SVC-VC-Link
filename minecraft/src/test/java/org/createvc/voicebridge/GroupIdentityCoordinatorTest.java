package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GroupIdentityCoordinatorTest {
    @Test
    void assignsOneStableSlotPerPlayerAndReportsOverflow() {
        GroupIdentityCoordinator coordinator = new GroupIdentityCoordinator(2);
        UUID p1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID p2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID p3 = UUID.fromString("00000000-0000-0000-0000-000000000003");
        UUID group = UUID.randomUUID();

        var first = coordinator.reconcile(Map.of(p1, group, p2, group, p3, group));
        assertEquals(2, first.assignments().size());
        assertEquals(1, first.unassignedPlayers());
        assertEquals(1, first.groupCount());

        var second = coordinator.reconcile(Map.of(p1, group, p2, group));
        assertEquals(2, second.assignments().size());
        assertEquals(0, second.unassignedPlayers());
        assertEquals(first.assignments().get(0).slot(), second.assignments().get(0).slot());
    }

    @Test
    void removesAssignmentsForPlayersNoLongerInAnyGroup() {
        GroupIdentityCoordinator coordinator = new GroupIdentityCoordinator(2);
        UUID player = UUID.randomUUID(), group = UUID.randomUUID();
        coordinator.reconcile(Map.of(player, group));
        var afterLeave = coordinator.reconcile(Map.of());
        assertTrue(afterLeave.assignments().isEmpty());
        assertEquals(0, afterLeave.groupCount());
    }
}
