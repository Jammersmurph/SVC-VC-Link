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
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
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
        /** Discord category snowflake under which SVC group voice channels are created. */
        public String categoryId = "";
        public List<String> botTokens = new ArrayList<>();
        /** Explicit account links: Minecraft UUID string -> Discord user snowflake. */
        public Map<String, String> playerLinks = new HashMap<>();
        /** SVC group UUID -> Discord voice channel snowflake, persisted for cleanup/recovery. */
        public Map<String, String> channelMappings = new HashMap<>();
        /** Discord member IDs granted access per owned voice channel. */
        public Map<String, List<String>> channelMembers = new HashMap<>();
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
        if (data == null || data.botTokens == null || data.guildId == null || data.categoryId == null || data.playerLinks == null || data.channelMappings == null || data.channelMembers == null) {
            throw new IOException("Discord token config must contain guildId and botTokens");
        }
        if (!data.guildId.isBlank() && !data.guildId.matches("[0-9]{17,20}")) {
            throw new IOException("Invalid Discord guild ID");
        }
        if (!data.categoryId.isBlank() && !data.categoryId.matches("[0-9]{17,20}")) {
            throw new IOException("Invalid Discord category ID");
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
        Map<String, String> validLinks = new HashMap<>();
        for (Map.Entry<String, String> entry : data.playerLinks.entrySet()) {
            try { UUID.fromString(entry.getKey()); }
            catch (IllegalArgumentException exception) { throw new IOException("Invalid Minecraft UUID in playerLinks"); }
            String discordId = entry.getValue();
            if (discordId == null || !discordId.matches("[0-9]{17,20}")) {
                throw new IOException("Invalid Discord user ID in playerLinks");
            }
            if (validLinks.containsValue(discordId)) throw new IOException("A Discord account is linked to multiple Minecraft accounts");
            validLinks.put(entry.getKey(), discordId);
        }
        data.playerLinks = Map.copyOf(validLinks);
        Map<String, String> validChannels = new HashMap<>();
        Set<String> uniqueChannelIds = new HashSet<>();
        for (Map.Entry<String, String> entry : data.channelMappings.entrySet()) {
            try { UUID.fromString(entry.getKey()); }
            catch (IllegalArgumentException exception) { throw new IOException("Invalid SVC group UUID in channelMappings"); }
            String channelId = entry.getValue();
            if (channelId == null || !channelId.matches("[0-9]{17,20}")) {
                throw new IOException("Invalid Discord channel ID in channelMappings");
            }
            if (!uniqueChannelIds.add(channelId)) throw new IOException("A Discord channel is mapped to multiple SVC groups");
            validChannels.put(entry.getKey(), channelId);
        }
        data.channelMappings = Map.copyOf(validChannels);
        Map<String, List<String>> validMembers = new HashMap<>();
        for (Map.Entry<String, List<String>> entry : data.channelMembers.entrySet()) {
            if (!entry.getKey().matches("[0-9]{17,20}") || entry.getValue() == null) {
                throw new IOException("Invalid channelMembers entry");
            }
            List<String> ids = new ArrayList<>();
            for (String id : entry.getValue()) {
                if (id == null || !id.matches("[0-9]{17,20}")) throw new IOException("Invalid Discord user ID in channelMembers");
                if (!ids.contains(id)) ids.add(id);
            }
            validMembers.put(entry.getKey(), List.copyOf(ids));
        }
        Set<String> ownedChannelIds = new HashSet<>(validChannels.values());
        if (!ownedChannelIds.containsAll(validMembers.keySet())) {
            throw new IOException("channelMembers contains a channel not owned in channelMappings");
        }
        data.channelMembers = Map.copyOf(validMembers);
        return data;
    }

    /** Persist non-secret channel mappings atomically while preserving local credentials. */
    public static void saveChannelMappings(Map<String, String> mappings) throws IOException {
        Data data = load();
        Map<String, String> validated = new HashMap<>();
        for (Map.Entry<String, String> entry : mappings.entrySet()) {
            try { UUID.fromString(entry.getKey()); }
            catch (IllegalArgumentException exception) { throw new IOException("Invalid SVC group UUID"); }
            if (entry.getValue() == null || !entry.getValue().matches("[0-9]{17,20}")) {
                throw new IOException("Invalid Discord channel ID");
            }
            validated.put(entry.getKey(), entry.getValue());
        }
        data.channelMappings = Map.copyOf(validated);
        Path target = path();
        Path temporary = Files.createTempFile(target.getParent(), "svcdvclink-", ".tmp");
        try {
            Files.writeString(temporary, GSON.toJson(data) + System.lineSeparator(), StandardCharsets.UTF_8);
            restrictPermissions(temporary);
            try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (java.nio.file.AtomicMoveNotSupportedException exception) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            restrictPermissions(target);
        } finally { Files.deleteIfExists(temporary); }
    }

    public static void saveChannelState(Map<String, String> mappings, Map<String, List<String>> members) throws IOException {
        Data data = load();
        data.channelMappings = Map.copyOf(mappings);
        if (!new HashSet<>(mappings.values()).containsAll(members.keySet())) {
            throw new IOException("Channel member state references a channel not owned by this mod");
        }
        Map<String, List<String>> safeMembers = new HashMap<>();
        members.forEach((channel, ids) -> safeMembers.put(channel, List.copyOf(ids)));
        data.channelMembers = Map.copyOf(safeMembers);
        Path target = path();
        Path temporary = Files.createTempFile(target.getParent(), "svcdvclink-", ".tmp");
        try {
            Files.writeString(temporary, GSON.toJson(data) + System.lineSeparator(), StandardCharsets.UTF_8);
            restrictPermissions(temporary);
            try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (java.nio.file.AtomicMoveNotSupportedException exception) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
            restrictPermissions(target);
        } finally { Files.deleteIfExists(temporary); }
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
