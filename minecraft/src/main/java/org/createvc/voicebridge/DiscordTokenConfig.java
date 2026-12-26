package org.createvc.voicebridge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Set;

/**
 * Dedicated, local-only secrets file. Never send tokens to clients or logs.
 * Loading is intentionally independent of NeoForge SERVER configs, which may be synced.
 */
public final class DiscordTokenConfig {
    public static final String FILE_NAME = BridgeConfig.FILE;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private DiscordTokenConfig() {}

    public static final class Data {
        public boolean enabled;
        public int maxIdentities = 30;
        public String guildId = "";
        /** Discord category snowflake under which SVC group voice channels are created. */
        public String categoryId = "";
        public List<String> botTokens = new ArrayList<>();
        /** Staff roles allowed into password-protected groups; administrators already bypass channel restrictions. */
        public List<String> privateGroupRoleIds = new ArrayList<>();
        /** SVC group UUID -> Discord voice channel snowflake, persisted for cleanup/recovery. */
        public Map<String, String> channelMappings = new HashMap<>();
    }

    public static Path path() {
        return configDirectory.resolve(FILE_NAME);
    }

    static Path configDirectory = Path.of("config");

    /** Create an editable template if absent; never overwrite existing credentials. */
    public static void ensureTemplate() throws IOException {
        BridgeConfig.read(path());
    }

    public static Data load() throws IOException {
        return load(path());
    }

    static Data load(Path path) throws IOException {
        return decode(BridgeConfig.read(path).getAsJsonObject("discord"));
    }

    static Data decode(com.google.gson.JsonObject section) throws IOException {
        Data data;
        try {
            data = GSON.fromJson(section, Data.class);
        } catch (JsonParseException exception) {
            throw new IOException("Invalid Discord token config JSON (contents hidden)", exception);
        }
        if (data == null || data.maxIdentities < 1 || data.maxIdentities > 30 || data.botTokens == null || data.guildId == null || data.categoryId == null || data.channelMappings == null) {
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
        data.privateGroupRoleIds = validatePrivateRoles(data.privateGroupRoleIds, data.guildId);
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
        return data;
    }

    /** Persist non-secret channel mappings atomically while preserving local credentials. */
    public static synchronized void saveChannelMappings(Map<String, String> mappings) throws IOException {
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
        save(path(), data);
    }

    /** Slots are one-based in administrator commands. Preserve all other configuration. */
    public static synchronized int addBotToken(String token) throws IOException {
        return addBotToken(path(), token);
    }

    static synchronized int addBotToken(Path target, String token) throws IOException {
        if (token == null || token.isBlank() || token.length() > 512 || token.chars().anyMatch(Character::isWhitespace)) {
            throw new IOException("Token must be a single nonempty value, at most 512 characters.");
        }
        Data data = load(target);
        if (data.botTokens.contains(token)) throw new IOException("This token is already configured.");
        if (data.botTokens.size() >= 30) throw new IOException("The bot pool is full (30 tokens).");
        List<String> tokens = new ArrayList<>(data.botTokens);
        tokens.add(token);
        data.botTokens = List.copyOf(tokens);
        save(target, data);
        return tokens.size();
    }

    public static synchronized void removeBotToken(int slot) throws IOException {
        removeBotToken(path(), slot);
    }

    static synchronized void removeBotToken(Path target, int slot) throws IOException {
        Data data = load(target);
        if (slot < 1 || slot > data.botTokens.size()) throw new IOException("No bot is configured in that slot.");
        List<String> tokens = new ArrayList<>(data.botTokens);
        tokens.remove(slot - 1);
        data.botTokens = List.copyOf(tokens);
        save(target, data);
    }

    public static synchronized void setDestination(String field, String id) throws IOException {
        setDestination(path(), field, id);
    }

    static synchronized void setDestination(Path target, String field, String id) throws IOException {
        if (!id.matches("[0-9]{17,20}")) throw new IOException("Use a Discord ID (17–20 digits).");
        Data data = load(target);
        String previous = switch (field) {
            case "guild" -> data.guildId;
            case "category" -> data.categoryId;
            default -> throw new IOException("Unknown Discord setting.");
        };
        if (!previous.equals(id) && !data.channelMappings.isEmpty()) {
            throw new IOException("Cannot change the destination while owned channel mappings remain. Clean up groups in the old destination first.");
        }
        if (field.equals("guild")) {
            if (!data.guildId.equals(id)) {
                data.categoryId = "";
                data.privateGroupRoleIds = List.of();
            }
            data.guildId = id;
        } else data.categoryId = id;
        save(target, data);
    }

    private static List<String> validatePrivateRoles(List<String> roles, String guildId) throws IOException {
        if (roles == null || roles.size() > 30) throw new IOException("Use at most 30 private-group role IDs.");
        Set<String> unique = new java.util.LinkedHashSet<>();
        for (String id : roles) {
            if (id == null || !id.matches("[0-9]{17,20}") || id.equals(guildId) || !unique.add(id)) {
                throw new IOException("Private-group roles must be unique role IDs, not @everyone.");
            }
        }
        return List.copyOf(unique);
    }

    public static synchronized void editPrivateRole(String operation, String roleId) throws IOException {
        editPrivateRole(path(), operation, roleId);
    }

    static synchronized void editPrivateRole(Path target, String operation, String roleId) throws IOException {
        Data data = load(target);
        List<String> roles = new ArrayList<>(data.privateGroupRoleIds);
        switch (operation) {
            case "add" -> { if (!roles.contains(roleId)) roles.add(roleId); }
            case "remove" -> roles.remove(roleId);
            case "clear" -> roles.clear();
            default -> throw new IOException("Unknown private-role operation.");
        }
        data.privateGroupRoleIds = validatePrivateRoles(roles, data.guildId);
        save(target, data);
    }

    private static void save(Path target, Data data) throws IOException {
        BridgeConfig.update(target, "discord", data);
    }
}
