package org.createvc.voicebridge;

import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Credential validation without opening another gateway or exposing HTTP error bodies. */
public final class DiscordBotSetup {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
    // Manage Channels, Manage Roles (channel overrides), View, Connect, Speak, Use VAD, Change Nickname.
    static final long INVITE_PERMISSIONS = 372245520L;

    public record Application(String id) {
        public Application {
            if (id == null || !id.matches("[0-9]{17,20}")) throw new IllegalArgumentException("Invalid application ID");
        }

        public String inviteUrl(String guildId) {
            if (guildId == null || (!guildId.isEmpty() && !guildId.matches("[0-9]{17,20}"))) {
                throw new IllegalArgumentException("Invalid guild ID");
            }
            return "https://discord.com/oauth2/authorize?client_id=" + id
                    + "&scope=bot&permissions=" + INVITE_PERMISSIONS
                    + (guildId.isEmpty() ? "" : "&guild_id=" + guildId + "&disable_guild_select=true");
        }
    }

    public static CompletableFuture<Application> validate(String token) {
        if (token == null || token.isBlank() || token.length() > 512
                || token.chars().anyMatch(c -> c < 33 || c > 126)) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Invalid token format"));
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://discord.com/api/v10/oauth2/applications/@me"))
                .timeout(Duration.ofSeconds(15)).header("Authorization", "Bot " + token)
                .header("User-Agent", "SVC-DVC-Link (bot setup)").GET().build();
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response ->
                parseResponse(response.statusCode(), response.body()));
    }

    static Application parseResponse(int status, String body) {
        if (status == 401 || status == 403) throw new IllegalArgumentException("Discord rejected this bot token");
        if (status != 200) throw new IllegalArgumentException("Discord validation unavailable");
        try {
            return new Application(JsonParser.parseString(body).getAsJsonObject().get("id").getAsString());
        } catch (RuntimeException exception) {
            // Never propagate response bodies, credentials or third-party exception messages.
            throw new IllegalArgumentException("Invalid Discord application response");
        }
    }

    private DiscordBotSetup() {}
}
