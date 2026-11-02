package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BotNicknameLeaseTest {
    @Test void temporarilyUsesPlayerNamesAndRestoresOriginalNickname() {
        var lease = new BotNicknameLease("SVC Link 1");
        assertEquals("DelaneyHoll", lease.assign("DelaneyHoll").orElseThrow().nickname());
        assertTrue(lease.assign("DelaneyHoll").isEmpty());
        assertEquals("OtherPlayer", lease.assign("OtherPlayer").orElseThrow().nickname());
        assertEquals("SVC Link 1", lease.assign(null).orElseThrow().nickname());
        assertTrue(lease.assign(null).isEmpty());
    }

    @Test void restoresNoNicknameAndIgnoresStaleFailures() {
        var lease = new BotNicknameLease(null);
        var first = lease.assign("First").orElseThrow();
        var second = lease.assign("Second").orElseThrow();
        lease.failed(first);
        assertTrue(lease.assign("Second").isEmpty());
        lease.failed(second);
        assertTrue(lease.assign("Second").isPresent());
        assertNull(lease.assign(null).orElseThrow().nickname());
    }
}
