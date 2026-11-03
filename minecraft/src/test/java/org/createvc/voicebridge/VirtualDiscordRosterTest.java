package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class VirtualDiscordRosterTest {
    private final UUID player = UUID.randomUUID(), otherPlayer = UUID.randomUUID();
    private final UUID first = UUID.randomUUID(), second = UUID.randomUUID();
    private final DiscordPresenceTracker.Participant alice = new DiscordPresenceTracker.Participant("111111111111111111", "Alice");
    private final DiscordPresenceTracker.Participant bob = new DiscordPresenceTracker.Participant("222222222222222222", "Bob");

    @Test void sendsOnlyTheRecipientsOwnGroupAndDoesNotChangeRealMembership() {
        var roster = new VirtualDiscordRoster();
        var membership = Map.of(player, first, otherPlayer, second);
        var updates = roster.changes(membership, Map.of(first, List.of(alice), second, List.of(bob)), membership.keySet());
        assertEquals(2, updates.size());
        for (var update : updates) {
            var entry = update.upserts().getFirst();
            assertEquals(membership.get(update.recipient()), entry.groupId());
            assertEquals(update.recipient().equals(player) ? "[Discord] Alice" : "[Discord] Bob", entry.name());
            assertTrue(update.removals().isEmpty());
        }
        assertEquals(Map.of(player, first, otherPlayer, second), membership);
    }

    @Test void failedDeliveryIsRetriedAndRenamesKeepTheSameVirtualIdentity() {
        var roster = new VirtualDiscordRoster();
        var membership = Map.of(player, first);
        var people = Map.of(first, List.of(alice));
        var update = roster.changes(membership, people, Set.of(player)).getFirst();
        assertEquals(List.of(update), roster.changes(membership, people, Set.of(player)));
        roster.commit(update);
        assertTrue(roster.changes(membership, people, Set.of(player)).isEmpty());
        var renamed = new DiscordPresenceTracker.Participant(alice.id(), "New name");
        var rename = roster.changes(membership, Map.of(first, List.of(renamed)), Set.of(player)).getFirst();
        assertTrue(rename.removals().isEmpty());
        assertEquals(update.upserts().getFirst().id(), rename.upserts().getFirst().id());
        assertEquals("[Discord] New name", rename.upserts().getFirst().name());
    }

    @Test void movingOrLeavingGroupsRemovesPreviousEntries() {
        var roster = new VirtualDiscordRoster();
        var people = Map.of(first, List.of(alice), second, List.of(bob));
        var initial = roster.changes(Map.of(player, first), people, Set.of(player)).getFirst();
        roster.commit(initial);
        var move = roster.changes(Map.of(player, second), people, Set.of(player)).getFirst();
        assertEquals(List.of(initial.upserts().getFirst().id()), move.removals());
        assertEquals("[Discord] Bob", move.upserts().getFirst().name());
        roster.commit(move);
        var leave = roster.changes(Map.of(), people, Set.of(player)).getFirst();
        assertEquals(List.of(move.upserts().getFirst().id()), leave.removals());
        assertTrue(leave.upserts().isEmpty());
        roster.commit(leave);
        assertTrue(roster.changes(Map.of(), people, Set.of(player)).isEmpty());
    }

    @Test void reconnectResendsCurrentEntriesWithoutForgettingPendingRemovals() {
        var roster = new VirtualDiscordRoster();
        var membership = Map.of(player, first);
        var initial = roster.changes(membership, Map.of(first, List.of(alice, bob)), Set.of(player)).getFirst();
        roster.commit(initial);
        roster.invalidate(player);
        var reconnect = roster.changes(membership, Map.of(first, List.of(alice)), Set.of(player)).getFirst();
        assertEquals(1, reconnect.upserts().size());
        assertEquals(List.of(VirtualDiscordRoster.memberId(first, bob.id())), reconnect.removals());
        roster.commit(reconnect);
        assertTrue(roster.changes(membership, Map.of(first, List.of(alice)), Set.of(player)).isEmpty());
        roster.forget(player);
        assertTrue(roster.changes(Map.of(), Map.of(), Set.of()).isEmpty());
    }

    @Test void neverOverwritesRealPlayerIdsAndScopesSyntheticIdsByGroup() {
        UUID virtual = VirtualDiscordRoster.memberId(first, alice.id());
        assertEquals(virtual, VirtualDiscordRoster.memberId(first, alice.id()));
        assertNotEquals(virtual, VirtualDiscordRoster.memberId(second, alice.id()));
        assertNotEquals(virtual, VirtualDiscordRoster.memberId(first, bob.id()));
        var roster = new VirtualDiscordRoster();
        assertTrue(roster.changes(Map.of(player, first), Map.of(first, List.of(alice)), Set.of(player, virtual)).isEmpty());
    }
}
