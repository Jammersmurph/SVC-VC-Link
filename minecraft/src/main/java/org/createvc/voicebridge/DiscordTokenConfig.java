package org.createvc.voicebridge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Dedicated, local-only secrets file. Never send tokens to clients, logs or commands.
 * Loading is intentionally independent of NeoForge SERVER configs, which may be synced.
 */
public final class DiscordTokenConfig {
    public static final String FILE_NAME = "svcdvclink-discord.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private DiscordTokenConfig() {}

    public static final class Data {
        public String guildId = "";
        public List<String> botTokens = new ArrayList<>();
    }

    public static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
    }

    /** Create an editable template if absent; never overwrite existing credentials. */
    public static void ensureTemplate() throws IOException {
        Path path = path();
        Files.createDirectories(path.getParent());
        if (Files.notExists(path)) {
            try {
                Files.writeString(path, GSON.toJson(new Data()) + System.lineSeparator(),
                        StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW);
            } catch (java.nio.file.FileAlreadyExistsException ignored) {
                // Another startup path created the template.
            }
        }
        restrictPermissions(path);
    }

    public static Data load() throws IOException {
        ensureTemplate();
        Data data;
        try (Reader reader = Files.newBufferedReader(path(), StandardCharsets.UTF_8)) {
            data = GSON.fromJson(reader, Data.class);
        } catch (JsonParseException exception) {
            throw new IOException("Invalid Discord token config JSON (contents hidden)", exception);
        }
        if (data == null || data.botTokens == null || data.guildId == null) {
            throw new IOException("Discord token config must contain guildId and botTokens");
        }
        Set<String> unique = new HashSet<>();
        List<String> cleaned = new ArrayList<>();
        for (String token : data.botTokens) {
            if (token == null || token.isBlank() || !token.equals(token.trim())) {
                throw new IOException("Bot tokens must be nonempty strings without surrounding whitespace");
            }
            if (!unique.add(token)) throw new IOException("Duplicate bot token in config");
            cleaned.add(token);
        }
        data.botTokens = List.copyOf(cleaned);
        return data;
    }

    private static void restrictPermissions(Path path) {
        try {
            Files.setPosixFilePermissions(path, Set.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows and some filesystems do not support POSIX file permissions.
        }
    }
}
