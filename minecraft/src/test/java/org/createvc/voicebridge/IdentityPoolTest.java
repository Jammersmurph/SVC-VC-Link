package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class IdentityPoolTest {
    @Test
    void leasesAreStableAndReleasedSlotsAreReusable() {
        IdentityPool pool = new IdentityPool(2);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), third = UUID.randomUUID();
        Integer firstSlot = pool.assign(first);
        assertNotNull(firstSlot);
        assertEquals(firstSlot, pool.assign(first));
        assertNotNull(pool.assign(second));
        assertNull(pool.assign(third));
        pool.release(first);
        assertNotNull(pool.assign(third));
        assertEquals(2, pool.assignedPlayers().size());
    }

    @Test
    void reconcileRemovesDepartedPlayers() {
        IdentityPool pool = new IdentityPool(2);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        pool.assign(first);
        pool.assign(second);
        pool.reconcile(Set.of(second));
        assertEquals(java.util.List.of(second), pool.assignedPlayers());
    }

    @Test
    void respectsConfiguredCapacityAboveThirty() {
        var pool = new IdentityPool(64);
        for (int i = 0; i < 64; i++) assertEquals(i, pool.assign(UUID.randomUUID()));
        assertNull(pool.assign(UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class, () -> new IdentityPool(0));
    }
}
