package org.createvc.voicebridge;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;

/** Called on a worker thread. Never send the bot token to discovery or follow redirects. */
final class FluxerBotSetup {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    static String validate(FluxerConfig cfg, String token) throws IOException, InterruptedException {
        if (!FluxerConfig.validToken(token)) throw new IOException("Invalid token format");
        var endpoints = cfg.apiUrl.isEmpty() && cfg.gatewayUrl.isEmpty()
                ? FluxerConfig.Endpoints.discover(JsonParser.parseString(get(
                        FluxerConfig.secure(cfg.instance,"https").toString().replaceAll("/+$","")
                                + "/.well-known/fluxer",null)).getAsJsonObject())
                : FluxerConfig.Endpoints.explicit(cfg.apiUrl,cfg.gatewayUrl);
        String body = get(endpoints.api() + "/applications/@me", token);
        return invite(endpoints,body,cfg.guildId);
    }

    private static String get(String url, String token) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("User-Agent","SVC-VC Link (bot setup)");
        if (token != null) request.header("Authorization","Bot " + token);
        var response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("Fluxer request failed");
        return response.body();
    }

    static String invite(FluxerConfig.Endpoints endpoints, String body, String guild) throws IOException {
        var application = JsonParser.parseString(body).getAsJsonObject();
        String id = FluxerGateway.text(application,"id");
        if (!FluxerConfig.id(id) || (!guild.isEmpty() && !FluxerConfig.id(guild))
                || "true".equals(FluxerGateway.text(application,"bot_require_code_grant")))
            throw new IOException("Invalid bot application or code grant required");
        return endpoints.api() + "/oauth2/authorize?response_type=code&client_id=" + id
                + "&scope=bot&permissions=372245520" + (guild.isEmpty() ? "" : "&guild_id=" + guild);
    }
}
