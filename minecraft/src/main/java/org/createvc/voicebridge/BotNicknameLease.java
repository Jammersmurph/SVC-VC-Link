package org.createvc.voicebridge;

import java.util.Objects;
import java.util.Optional;

/** Retains the original guild nickname across player changes and asynchronous updates. */
final class BotNicknameLease {
    record Update(long revision, String nickname) {}
    private final String original;
    private String requested;
    private boolean valid = true;
    private long revision;

    BotNicknameLease(String original) { this.original = original; this.requested = original; }

    static BotNicknameLease recover(String original) {
        var lease = new BotNicknameLease(original);
        lease.valid = false;
        return lease;
    }

    synchronized boolean isCurrent(Update update) { return revision == update.revision(); }
    String original() { return original; }

    synchronized Optional<Update> assign(String playerName) {
        String next = playerName == null ? original : playerName;
        if (valid && Objects.equals(next, requested)) return Optional.empty();
        requested = next;
        valid = true;
        return Optional.of(new Update(++revision, next));
    }

    synchronized void failed(Update update) {
        if (update.revision() == revision) valid = false;
    }
}
