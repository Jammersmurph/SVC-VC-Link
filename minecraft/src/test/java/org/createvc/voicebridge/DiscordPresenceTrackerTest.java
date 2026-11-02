package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class DiscordPresenceTrackerTest {
    private final UUID firstGroup = UUID.randomUUID(), secondGroup = UUID.randomUUID();
    private final DiscordPresenceTracker.Participant alice = person("111111111111111111", "Alice");
    private final DiscordPresenceTracker.Participant bob = person("222222222222222222", "Bob");

    @Test void computesJoinsLeavesAndKeepsRostersIsolatedByGroup() {
        var tracker = new DiscordPresenceTracker();
        var changes = tracker.update(Map.of(firstGroup, List.of(alice), secondGroup, List.of(bob)));
        assertEquals(2, changes.size());
        assertEquals(List.of(alice), tracker.participants(firstGroup));
        assertEquals(List.of(bob), tracker.participants(secondGroup));
        assertTrue(tracker.participants(UUID.randomUUID()).isEmpty());
        assertTrue(tracker.update(Map.of(firstGroup, List.of(alice), secondGroup, List.of(bob))).isEmpty());
        changes = tracker.update(Map.of(secondGroup, List.of(bob)));
        assertEquals(List.of(new DiscordPresenceTracker.Change(firstGroup, List.of(), List.of(alice))), changes);
        assertTrue(tracker.participants(firstGroup).isEmpty());
    }

    @Test void deduplicatesParticipantsAndTreatsRenameAsAnUpdateNotAJoin() {
        var tracker = new DiscordPresenceTracker();
        tracker.update(Map.of(firstGroup, List.of(alice, alice)));
        assertEquals(1, tracker.participants(firstGroup).size());
        var renamed = person(alice.id(), "New nickname");
        assertTrue(tracker.update(Map.of(firstGroup, List.of(renamed))).isEmpty());
        assertEquals(List.of(renamed), tracker.participants(firstGroup));
    }

    @Test void speechExpiresAndCannotCrossGroupsOrSurviveDeparture() {
        var tracker = new DiscordPresenceTracker();
        tracker.update(Map.of(firstGroup, List.of(alice), secondGroup, List.of(bob)));
        tracker.markSpeaking(firstGroup, alice.id(), 10);
        tracker.markSpeaking(firstGroup, bob.id(), 10); // A user from a different call must not leak into this group.
        assertEquals(List.of(alice), tracker.speakers(firstGroup, 1_000_000_010L));
        assertTrue(tracker.speakers(secondGroup, 11).isEmpty());
        assertTrue(tracker.speakers(firstGroup, 1_000_000_011L).isEmpty());
        tracker.update(Map.of());
        tracker.update(Map.of(firstGroup, List.of(alice)));
        assertTrue(tracker.speakers(firstGroup, 11).isEmpty());
        tracker.clear();
        assertTrue(tracker.participants(firstGroup).isEmpty());
    }

    @Test void sanitizesChatFormattingAndBoundsRosterSummaries() {
        var unsafe = person(alice.id(), "\u202E\u00a7Alice\n");
        assertEquals("Alice", unsafe.name());
        assertEquals("Discord user", person(alice.id(), "\n\u202E").name());
        assertEquals(32, person(alice.id(), "a".repeat(100)).name().length());
        assertEquals("Alice (+1 more)", DiscordPresenceTracker.names(List.of(alice, bob), 1));
        assertThrows(IllegalArgumentException.class, () -> person("invalid", "Alice"));
    }

    private static DiscordPresenceTracker.Participant person(String id, String name) {
        return new DiscordPresenceTracker.Participant(id, name);
    }
}
