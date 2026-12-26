package org.createvc.voicebridge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.UUID;

/** Record the bot's original community nickname before changing it, even if it was unset. */
final class NicknameJournal {
    private final Path file;

    NicknameJournal(String provider, String guild, String bot) {
        this(Path.of("cache","svcvclink"),provider,guild,bot);
    }

    NicknameJournal(Path directory, String provider, String guild, String bot) {
        String key = provider + "|" + guild + "|" + bot;
        file = directory.resolve(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)) + ".nick");
    }

    boolean pending() { return Files.exists(file); }

    String original() throws IOException {
        String name = Files.readString(file);
        return name.isEmpty() ? null : name;
    }

    void remember(String name) throws IOException {
        if (pending()) return;
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(),"nick-", ".tmp");
        try {
            Files.writeString(tmp,name == null ? "" : name);
            Files.move(tmp,file);
        } finally { Files.deleteIfExists(tmp); }
    }

    void restored() throws IOException { Files.deleteIfExists(file); }
}
