package org.createvc.voicebridge;

import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;

/** Independent credentials and ownership state: never reuse Discord tokens or channel IDs. */
final class FluxerConfig {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    boolean enabled;
    String instance = "https://fluxer.com";
    String apiUrl = "", gatewayUrl = "";
    String guildId = "", categoryId = "";
    List<String> botTokens = List.of(), privateGroupRoleIds = List.of();
    Map<UUID, String> channelMappings = new HashMap<>();
    String owner = "";

    static boolean id(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) return false;
        try { return Long.parseLong(value) > 0; } catch (NumberFormatException invalid) { return false; }
    }

    static URI secure(String url, String scheme) {
        URI uri = URI.create(url);
        if (!scheme.equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getFragment() != null || uri.getQuery() != null) throw new IllegalArgumentException("Invalid Fluxer endpoint");
        return uri;
    }

    record Endpoints(String api, URI gateway) {
        static Endpoints discover(JsonObject manifest) {
            if (manifest.has("features") && manifest.getAsJsonObject("features").has("voice_enabled")
                    && !manifest.getAsJsonObject("features").get("voice_enabled").getAsBoolean())
                throw new IllegalArgumentException("Voice disabled");
            var endpoints = manifest.getAsJsonObject("endpoints");
            return explicit(endpoints.get(endpoints.has("api_public") ? "api_public" : "api").getAsString(),
                    endpoints.get("gateway").getAsString());
        }

        static Endpoints explicit(String base, String socket) {
            String api = secure(base, "https").toString().replaceAll("/+$", "");
            URI gateway = secure(socket, "wss");
            return new Endpoints(api.endsWith("/v1") ? api : api + "/v1", URI.create(gateway + "?v=1&encoding=json"));
        }
    }

    static FluxerConfig load(Path path) throws IOException {
        if (!Files.exists(path)) new FluxerConfig().save(path);
        var config = JSON.fromJson(Files.readString(path), FluxerConfig.class);
        if (config == null) throw new IOException("Empty Fluxer configuration");
        if (!config.enabled) return config;
        secure(config.instance, "https");
        config.instance = config.instance.replaceAll("/+$", "");
        String owner = config.instance + "/" + config.guildId + "/" + config.categoryId;
        if (!config.apiUrl.isEmpty() || !config.gatewayUrl.isEmpty()) {
            var endpoints = Endpoints.explicit(config.apiUrl, config.gatewayUrl);
            owner += "|" + endpoints.api() + "|" + endpoints.gateway();
        }
        if (!id(config.guildId) || !id(config.categoryId) || config.botTokens.isEmpty() || config.botTokens.size() > 30
                || config.botTokens.stream().anyMatch(t -> t == null || t.isBlank() || t.matches("(?s).*\\s.*"))
                || new HashSet<>(config.botTokens).size() != config.botTokens.size()
                || config.privateGroupRoleIds.stream().anyMatch(r -> !id(r) || r.equals(config.guildId))
                || config.channelMappings.values().stream().anyMatch(c -> !id(c))
                || new HashSet<>(config.channelMappings.values()).size() != config.channelMappings.size()
                || (!config.channelMappings.isEmpty() && !owner.equals(config.owner)))
            throw new IOException("Invalid Fluxer configuration or changed channel destination");
        config.owner = owner;
        return config;
    }

    synchronized void save(Path path) throws IOException {
        Path tmp = Files.createTempFile(path.getParent(), "fluxer-", ".tmp");
        try {
            if (Files.getFileStore(tmp).supportsFileAttributeView("posix"))
                Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
            Files.writeString(tmp, JSON.toJson(this));
            Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }
}
