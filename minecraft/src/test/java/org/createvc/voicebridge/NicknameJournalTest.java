package org.createvc.voicebridge;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class NicknameJournalTest {
    @TempDir Path dir;

    @Test void recoversOriginalAcrossRestartsAndIgnoresStaleRestore() throws Exception {
        new NicknameJournal(dir,"discord","123","789").remember("Lobby mic");
        var reopened = new NicknameJournal(dir,"discord","123","789");
        reopened.remember("LastPlayer");
        assertEquals("Lobby mic",reopened.original());
        var lease = BotNicknameLease.recover(reopened.original());
        var reset = lease.assign(null).orElseThrow();
        assertEquals("Lobby mic",reset.nickname());
        lease.assign("NewPlayer");
        assertFalse(lease.isCurrent(reset));
        assertFalse(new NicknameJournal(dir,"discord","123","999").pending());
        assertFalse(new NicknameJournal(dir,"https://flux.test/api","123","789").pending());
        reopened.restored();
        assertFalse(reopened.pending());
    }

    @Test void missingNicknameIsRestoredAsNull() throws Exception {
        var journal = new NicknameJournal(dir,"https://flux.test/api","123","789");
        journal.remember("");
        assertTrue(journal.pending());
        assertNull(journal.original());
    }
}
