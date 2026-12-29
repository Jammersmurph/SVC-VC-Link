package org.createvc.voicebridge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Guild-local profiles only. Voice and nickname changes never wait on this worker. */
final class BotProfiles implements AutoCloseable {
    static final String NOTICE = "The bridge manages this bot's community avatar and bio on startup, including the project website.";
    static final String WEBSITE = "https://jammersmurph.github.io/svc-vc/";
    static final String VERSION = version();

    private static String version() {
        try (var input = BotProfiles.class.getResourceAsStream("/svcvc-version.txt")) {
            return input == null ? "dev" : new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip();
        } catch (IOException unavailable) { return "dev"; }
    }
    static final String BIO = "SVC-VC Link • Minecraft voice chat for Discord and Fluxer\n" + WEBSITE;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    private final Set<String> checked = ConcurrentHashMap.newKeySet();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    void schedule(String api, String guild, String bot, String token, boolean fluxer) {
        if (!FluxerConfig.id(guild) || !FluxerConfig.id(bot) || !checked.add(bot)) return;
        try {
            worker.execute(() -> {
                try {
                    sync(api,guild,bot,token,fluxer);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                } catch (Exception failure) {
                    System.err.println("[SVC-VC Link] Guild profile check failed for bot " + bot
                            + " (" + failure.getClass().getSimpleName() + "); voice remains active.");
                }
            });
        } catch (RejectedExecutionException stopped) {
            // A late gateway event raced shutdown.
        }
    }

    static JsonObject changes(JsonObject member, JsonObject profile, String expectedHash, String image) {
        var body = new JsonObject();
        String current = FluxerGateway.text(member,"avatar");
        if (current.isBlank() || !current.equals(expectedHash)) body.addProperty("avatar",image);
        if (!BIO.equals(FluxerGateway.text(profile,"bio"))) body.addProperty("bio",BIO);
        return body;
    }

    void sync(String api, String guild, String bot, String token, boolean fluxer) throws Exception {
        String memberUrl = api + "/guilds/" + guild + "/members/@me";
        String profileUrl = api + "/users/" + bot + "/profile?guild_id=" + guild;
        JsonObject member, profile;
        if (fluxer) {
            var full = request(profileUrl,token,null);
            member = full.getAsJsonObject("guild_member");
            profile = full.has("guild_member_profile") && full.get("guild_member_profile").isJsonObject()
                    ? full.getAsJsonObject("guild_member_profile") : new JsonObject();
        } else {
            member = request(api + "/guilds/" + guild + "/members/" + bot,token,null);
            // Discord's member response can omit bio. In that case reassert it once per login.
            profile = member;
        }
        if (member == null || !member.has("user") || !bot.equals(FluxerGateway.text(member.getAsJsonObject("user"),"id"))) return;
        String image;
        try (var stream = BotProfiles.class.getResourceAsStream("/svcvc.png")) {
            if (stream == null) throw new IOException("Missing icon");
            image = "data:image/png;base64," + Base64.getEncoder().encodeToString(stream.readAllBytes());
        }
        // Providers re-encode uploads. Remember the returned avatar ID, not the image or credentials.
        String key = api + "|" + guild + "|" + bot + "|" + image;
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Path receipt = Path.of("cache","svcvclink",digest + ".avatar");
        String expected = Files.isRegularFile(receipt) ? Files.readString(receipt) : "";
        var body = changes(member,profile,expected,image);
        if (body.size() == 0) return;
        var result = request(memberUrl,token,body);
        if (body.has("avatar")) {
            String hash = FluxerGateway.text(result,"avatar");
            if (hash.isBlank()) throw new IOException("Missing avatar confirmation");
            Files.createDirectories(receipt.getParent());
            Files.writeString(receipt,hash);
        }
        if (fluxer && body.has("bio")) {
            var updated = request(profileUrl,token,null).getAsJsonObject("guild_member_profile");
            if (updated == null || !BIO.equals(FluxerGateway.text(updated,"bio")))
                System.err.println("[SVC-VC Link] Fluxer did not retain the community bio for bot " + bot + ".");
        }
    }

    private JsonObject request(String url, String token, JsonObject body) throws IOException, InterruptedException {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("Authorization","Bot " + token).header("User-Agent",url.startsWith("https://discord.com/")
                        ? "DiscordBot (" + WEBSITE + ", " + VERSION + ")" : "SVC-VC Link/" + VERSION);
        if (body != null) builder.header("Content-Type","application/json")
                .method("PATCH",HttpRequest.BodyPublishers.ofString(body.toString()));
        var result = client.send(builder.build(),HttpResponse.BodyHandlers.ofString());
        if (result.statusCode() != 200) throw new IOException("Profile request rejected");
        return JsonParser.parseString(result.body()).getAsJsonObject();
    }

    @Override public void close() {
        worker.shutdownNow();
        client.shutdownNow();
    }
}
