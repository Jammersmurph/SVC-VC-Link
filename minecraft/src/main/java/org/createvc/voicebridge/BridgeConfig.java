package org.createvc.voicebridge;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;

/** Local only. Never register this file as a client-synced NeoForge config. */
final class BridgeConfig {
    static final String FILE = "svcvclink.json";
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile Settings current = new Settings();

    static class Settings {
        boolean messages = true, actionBar = true, groupList = true;
        transient boolean enabled;
        transient int maxIdentities = 30;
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
                        case "maxIdentities" -> {
                            if (!value.matches("[1-9]|[12][0-9]|30")) throw new IOException("Invalid legacy capacity");
                            discord.addProperty("maxIdentities",Integer.parseInt(value));
                        }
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

    static synchronized void configure(Path path, String key, Object value) throws IOException {
        var root = read(path);
        if (!root.has("presence")) root.add("presence",JSON.toJsonTree(new Settings()));
        if (key != null) {
            switch (key) {
                case "enabled","maxIdentities" -> root.getAsJsonObject("discord").add(key,JSON.toJsonTree(value));
                case "presenceMessages" -> root.getAsJsonObject("presence").addProperty("messages",(Boolean)value);
                case "presenceGroupList" -> root.getAsJsonObject("presence").addProperty("groupList",(Boolean)value);
                case "presenceActionBar" -> root.getAsJsonObject("presence").addProperty("actionBar",(Boolean)value);
                default -> throw new IOException("Unknown setting");
            }
        }
        var next = JSON.fromJson(root.get("presence"),Settings.class);
        if (next == null) throw new IOException("Missing presence settings");
        var discord = DiscordTokenConfig.decode(root.getAsJsonObject("discord"));
        next.enabled = discord.enabled;
        next.maxIdentities = discord.maxIdentities;
        if (key != null) write(path,root);
        current = next;
    }
}
