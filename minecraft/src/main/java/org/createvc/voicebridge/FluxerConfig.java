package org.createvc.voicebridge;

import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.util.*;

/** Independent credentials and ownership state: never reuse Discord tokens or channel IDs. */
final class FluxerConfig {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    boolean enabled;
    String _comment = BridgeConfig.CAPACITY_NOTE;
    int maxIdentities = BridgeConfig.DEFAULT_MAX_IDENTITIES;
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
        return decode(BridgeConfig.read(path).getAsJsonObject("fluxer"));
    }

    static FluxerConfig decode(JsonObject section) throws IOException {
        BridgeConfig.validateCapacity(section);
        var config = JSON.fromJson(section, FluxerConfig.class);
        if (config == null || config.botTokens == null || config.channelMappings == null
                || config.botTokens.stream().anyMatch(t -> !validToken(t))
                || new HashSet<>(config.botTokens).size() != config.botTokens.size())
            throw new IOException("Invalid Fluxer bot pool");
        if (!config.enabled) return config;
        secure(config.instance, "https");
        config.instance = config.instance.replaceAll("/+$", "");
        String owner = config.instance + "/" + config.guildId + "/" + config.categoryId;
        if (!config.apiUrl.isEmpty() || !config.gatewayUrl.isEmpty()) {
            var endpoints = Endpoints.explicit(config.apiUrl, config.gatewayUrl);
            owner += "|" + endpoints.api() + "|" + endpoints.gateway();
        }
        if (!id(config.guildId) || !id(config.categoryId) || config.botTokens.isEmpty()
                || config.privateGroupRoleIds.stream().anyMatch(r -> !id(r) || r.equals(config.guildId))
                || config.channelMappings.values().stream().anyMatch(c -> !id(c))
                || new HashSet<>(config.channelMappings.values()).size() != config.channelMappings.size()
                || (!config.channelMappings.isEmpty() && !owner.equals(config.owner)))
            throw new IOException("Invalid Fluxer configuration or changed channel destination");
        config.owner = owner;
        return config;
    }

    synchronized void save(Path path) throws IOException {
        BridgeConfig.update(path,"fluxer",this);
    }

    static boolean validToken(String token) {
        return token != null && !token.isEmpty() && token.length() <= 512
                && token.chars().allMatch(c -> c >= 33 && c <= 126);
    }

    static FluxerConfig edit(Path path, java.util.function.Consumer<FluxerConfig> change) throws IOException {
        synchronized (BridgeConfig.class) {
            var next = load(path);
            change.accept(next);
            next = decode(JSON.toJsonTree(next).getAsJsonObject());
            next.save(path);
            return next;
        }
    }

    void editPrivateRole(String operation, String roleId) {
        if (!operation.equals("clear") && (!id(roleId) || roleId.equals(guildId)))
            throw new IllegalArgumentException("Invalid Fluxer role");
        var roles = new LinkedHashSet<>(privateGroupRoleIds);
        switch (operation) {
            case "add" -> roles.add(roleId);
            case "remove" -> roles.remove(roleId);
            case "clear" -> roles.clear();
            default -> throw new IllegalArgumentException("Unknown role operation");
        }
        privateGroupRoleIds = List.copyOf(roles);
    }

    static int add(Path path, FluxerConfig validated, String token) throws IOException {
        return edit(path, cfg -> {
            if (!Objects.equals(cfg.instance,validated.instance) || !Objects.equals(cfg.apiUrl,validated.apiUrl)
                    || !Objects.equals(cfg.gatewayUrl,validated.gatewayUrl) || !Objects.equals(cfg.guildId,validated.guildId))
                throw new IllegalStateException("Destination changed");
            cfg.botTokens = new ArrayList<>(cfg.botTokens);
            cfg.botTokens.add(token);
        }).botTokens.size();
    }

    static FluxerConfig remove(Path path, int slot) throws IOException {
        return edit(path, cfg -> {
            cfg.botTokens = new ArrayList<>(cfg.botTokens);
            cfg.botTokens.remove(slot - 1);
            if (cfg.botTokens.isEmpty()) cfg.enabled = false;
        });
    }
}
