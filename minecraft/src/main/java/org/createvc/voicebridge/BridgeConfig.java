package org.createvc.voicebridge;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;

/** Local only. Never register this file as a client-synced NeoForge config. */
final class BridgeConfig {
    static final String FILE = "svcvclink.json";
    static final int DEFAULT_MAX_IDENTITIES = 20;
    private static final String CAPACITY_TEMPLATE = "Leave maxIdentities at %d unless you run a large server with a large community. Each active bot uses a separate connection.";
    static final String CAPACITY_NOTE = CAPACITY_TEMPLATE.formatted(DEFAULT_MAX_IDENTITIES);
    private static final JsonPrimitive OLD_CAPACITY_NOTE = new JsonPrimitive(CAPACITY_TEMPLATE.formatted(30));
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile Settings current = new Settings();

    static class Settings {
        boolean messages = true, actionBar = true, groupList = true;
        Display discord, fluxer;
        Display display(DiscordPresenceTracker.Platform platform) {
            Display override = platform == DiscordPresenceTracker.Platform.FLUXER ? fluxer : discord;
            return override == null ? new Display(messages, actionBar, groupList) : override;
        }
        transient boolean enabled;
        transient int maxIdentities = DEFAULT_MAX_IDENTITIES;
    }
    static final class Display {
        boolean messages = true, actionBar = true, groupList = true;
        Display() {}
        Display(boolean messages, boolean actionBar, boolean groupList) {
            this.messages = messages;
            this.actionBar = actionBar;
            this.groupList = groupList;
        }
    }

    static Settings settings() { return current; }

    private static JsonObject parse(Path path) throws IOException {
        try {
            return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid voice bridge JSON (contents hidden)");
        }
    }

    static synchronized JsonObject read(Path path) throws IOException {
        if (Files.notExists(path)) {
            Files.createDirectories(path.getParent());
            var root = new JsonObject();
            var discord = JSON.toJsonTree(new DiscordTokenConfig.Data()).getAsJsonObject();
            var fluxer = JSON.toJsonTree(new FluxerConfig()).getAsJsonObject();
            var presence = new Settings();
            Path oldDiscord = path.resolveSibling("svcdvclink-discord.json");
            Path oldFluxer = path.resolveSibling("svcdvclink-fluxer.json");
            Path toml = path.resolveSibling("svcdvclink-server.toml");
            if (Files.exists(oldDiscord)) parse(oldDiscord).entrySet().forEach(e -> discord.add(e.getKey(),e.getValue()));
            if (Files.exists(oldFluxer)) parse(oldFluxer).entrySet().forEach(e -> fluxer.add(e.getKey(),e.getValue()));
            if (Files.exists(toml)) {
                for (String line : Files.readAllLines(toml)) {
                    String[] pair = line.split("#",2)[0].split("=",2);
                    if (pair.length != 2) continue;
                    String value = pair[1].strip();
                    switch (pair[0].strip()) {
                        case "enabled" -> discord.addProperty("enabled", flag(value));
                        case "maxIdentities" -> discord.addProperty("maxIdentities", positiveCapacity(value));
                        case "discordPresenceMessages" -> presence.messages = flag(value);
                        case "discordPresenceActionBar" -> presence.actionBar = flag(value);
                        case "discordPresenceGroupList" -> presence.groupList = flag(value);
                    }
                }
            }
            root.add("presence",JSON.toJsonTree(presence));
            root.add("discord",discord);
            root.add("fluxer",fluxer);
            DiscordTokenConfig.decode(discord);
            FluxerConfig.decode(fluxer);
            write(path,root);
        }
        var root = parse(path);
        if (!root.has("discord") && !root.has("fluxer") && !path.endsWith(FILE)) {
            var legacy = new JsonObject();
            legacy.add("discord",root);
            legacy.add("fluxer",JSON.toJsonTree(new FluxerConfig()));
            root = legacy;
        }
        for (String key : new String[]{"discord","fluxer"}) {
            if (!root.has(key) || !root.get(key).isJsonObject()) throw new IOException("Missing " + key + " section");
        }
        return root;
    }

    private static boolean flag(String value) throws IOException {
        if (!value.equals("true") && !value.equals("false")) throw new IOException("Invalid legacy switch");
        return Boolean.parseBoolean(value);
    }

    // Gson's tree adapter can silently narrow fractional or oversized numbers to int.
    static void validateCapacity(JsonObject section) throws IOException {
        if (!section.has("maxIdentities")) return;
        var value = section.get("maxIdentities");
        if (!value.isJsonPrimitive()) throw new IOException("Invalid maxIdentities");
        positiveCapacity(value.getAsString());
    }

    private static int positiveCapacity(String value) throws IOException {
        try {
            int count = Integer.parseInt(value);
            if (count > 0) return count;
        } catch (NumberFormatException ignored) {}
        throw new IOException("maxIdentities must be a positive integer");
    }

    private static boolean addCapacityNote(JsonObject section) {
        // Refresh only the previous generated advice, preserving custom notes and saved limits.
        if (OLD_CAPACITY_NOTE.equals(section.get("_comment")))
            section.remove("_comment");
        if (section.has("_comment") && section.has("maxIdentities")) return false;
        if (!section.has("_comment")) section.addProperty("_comment", CAPACITY_NOTE);
        var limit = section.remove("maxIdentities");
        if (limit == null) section.addProperty("maxIdentities", DEFAULT_MAX_IDENTITIES);
        else section.add("maxIdentities", limit);
        return true;
    }

    static synchronized void update(Path path, String key, Object section) throws IOException {
        var root = read(path);
        root.add(key,JSON.toJsonTree(section));
        write(path,root);
    }

    private static void write(Path path, JsonObject root) throws IOException {
        Path tmp = Files.createTempFile(path.getParent(),"svcvc-", ".tmp");
        try {
            if (Files.getFileStore(tmp).supportsFileAttributeView("posix"))
                Files.setPosixFilePermissions(tmp,PosixFilePermissions.fromString("rw-------"));
            Files.writeString(tmp,JSON.toJson(root) + System.lineSeparator());
            try { Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(tmp); }
    }

    static synchronized void reloadPresence(Path path) throws IOException {
        var root = read(path);
        var next = root.has("presence") ? JSON.fromJson(root.get("presence"), Settings.class) : new Settings();
        if (next == null) throw new IOException("Missing presence settings");
        next.enabled = current.enabled;
        next.maxIdentities = current.maxIdentities;
        current = next;
    }

    static synchronized void setPresence(Path path, DiscordPresenceTracker.Platform platform,
                                         String key, boolean value) throws IOException {
        var root = read(path);
        if (!root.has("presence")) root.add("presence",JSON.toJsonTree(new Settings()));
        var section = root.getAsJsonObject("presence");
        var display = JSON.toJsonTree(JSON.fromJson(section, Settings.class).display(platform)).getAsJsonObject();
        switch (key) {
            case "messages", "groupList", "actionBar" -> display.addProperty(key, value);
            default -> throw new IOException("Unknown presence setting");
        }
        section.add(platform.key, display);
        var next = JSON.fromJson(root.get("presence"), Settings.class);
        next.enabled = current.enabled;
        next.maxIdentities = current.maxIdentities;
        write(path, root);
        current = next;
    }

    static synchronized void configure(Path path, String key, Object value) throws IOException {
        var root = read(path);
        if (!root.has("presence")) root.add("presence",JSON.toJsonTree(new Settings()));
        if (key != null) {
            switch (key) {
                case "enabled","maxIdentities" -> root.getAsJsonObject("discord").add(key,JSON.toJsonTree(value));
                default -> throw new IOException("Unknown setting");
            }
        }
        var next = JSON.fromJson(root.get("presence"),Settings.class);
        if (next == null) throw new IOException("Missing presence settings");
        var discord = DiscordTokenConfig.decode(root.getAsJsonObject("discord"));
        next.enabled = discord.enabled;
        next.maxIdentities = discord.maxIdentities;
        boolean updated = addCapacityNote(root.getAsJsonObject("discord"));
        updated |= addCapacityNote(root.getAsJsonObject("fluxer"));
        if (key != null || updated) write(path,root);
        current = next;
    }
}
