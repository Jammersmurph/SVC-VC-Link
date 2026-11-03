package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class BridgeDisplayNamesTest {
    private final UUID id = UUID.fromString("12345678-0000-0000-0000-000000000000");

    @Test void preservesReadableGroupNamesAndSpaces() {
        assertEquals("group1", BridgeDisplayNames.channelName("group1", id));
        assertEquals("My SVC Group", BridgeDisplayNames.channelName("  My SVC Group  ", id));
    }

    @Test void cleansControlCharactersAndFallsBackForEmptyNames() {
        assertEquals("group1", BridgeDisplayNames.channelName("\u202Egroup\n1", id));
        assertEquals("SVC group 12345678", BridgeDisplayNames.channelName(" \n ", id));
        assertEquals("SVC group 12345678", BridgeDisplayNames.channelName(null, id));
    }

    @Test void truncatesWithoutBreakingUnicodePairs() {
        String name = BridgeDisplayNames.channelName("x".repeat(99) + "😀", id);
        assertEquals("x".repeat(99), name);
        assertEquals(100, BridgeDisplayNames.channelName("x".repeat(120), id).length());
    }
}
