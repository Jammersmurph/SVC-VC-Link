package org.createvc.voicebridge;

import com.google.gson.*;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.createvc.voicebridge.FluxerGateway.text;

/** The control worker owns REST and assignments. Audio never waits on HTTP or gateway login. */
final class FluxerBridge implements AutoCloseable {
    private final Path path;
    private final FluxerConfig config;
    private final BotProfiles profiles = new BotProfiles();
    private final DiscordPresenceTracker presence;
    private final PersonalSessions sessions;
    volatile Map<UUID,String> playerNames = Map.of();
    private final Map<Integer,NicknameJournal> nicknames = new ConcurrentHashMap<>();
    private final Map<Integer,String> appliedNames = new HashMap<>();
    private final GroupIdentityCoordinator identities;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ScheduledExecutorService control = executor("control"), timer = executor("heartbeat"), audio = executor("audio");
    private final Map<String, String> occupants = new ConcurrentHashMap<>();
    private final Map<String, Optional<DiscordPresenceTracker.Participant>> users = new HashMap<>();
    private final Map<UUID, String> policies = new HashMap<>();
    private final Map<UUID, FluxerPlayback> streams = new HashMap<>();
    private final List<FluxerGateway> bots = new CopyOnWriteArrayList<>();
    private volatile Map<UUID, Route> routes = Map.of();
    private volatile Map<UUID, List<DiscordPresenceTracker.Participant>> people = Map.of();
    private volatile boolean closed, haveSnapshot;
    private volatile String state = "starting";
    private volatile long received, filtered, noTarget, sent, audioErrors, decoded, invalid;
    private FluxerConfig.Endpoints endpoints;
    private FluxerGateway.Voice voice;
    private final byte[] packet = new byte[1510];
    private VoicechatServerApi api;
    private record Route(UUID group, String channel, FluxerGateway bot, boolean receive) {}

    private static ScheduledExecutorService executor(String task) {
        return Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("svc-fluxer-" + task).factory());
    }

    FluxerBridge(Path path, FluxerConfig config, DiscordPresenceTracker presence, PersonalSessions sessions) {
        this.sessions = sessions;
        this.path = path;
        this.config = config;
        this.presence = presence;
        identities = new GroupIdentityCoordinator(capacity());
    }

    void start() {
        control.scheduleWithFixedDelay(() -> {
            try { reconcile(); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            catch (Exception | LinkageError failure) {
                String reason = "sync failed (" + failure.getClass().getSimpleName() + ")";
                if (!state.equals(reason)) System.err.println("[SVC-VC Link] Fluxer " + reason + "; retrying.");
                state = reason;
            } finally {
                if (!closed && endpoints != null) updateNicknames();
            }
        }, 0, 3, TimeUnit.SECONDS);
        audio.scheduleWithFixedDelay(() -> {
            try { drain(); } catch (RuntimeException error) {
                if (++audioErrors == 1) System.err.println("[SVC-VC Link] Fluxer receive failed: " + error.getClass().getSimpleName());
            }
        }, 10, 10, TimeUnit.MILLISECONDS);
    }

    int capacity() { return Math.min(config.maxIdentities,config.botTokens.size()); }

    void requestSync() {
        // Invalidate cached channel permissions on the control worker before its next pass.
        control.execute(policies::clear);
    }

    List<String> readyIds() {
        return bots.stream().map(b -> b.closed || b.user == null ? "" : b.user).toList();
    }

    String status() {
        return "Fluxer: " + state + "; " + bots.stream().filter(b -> !b.closed && b.user != null).count()
                + "/" + capacity() + " gateways ready, " + bots.stream().filter(b -> b.handle != 0).count()
                + " voice connections, " + people.values().stream().mapToInt(List::size).sum()
                + " human participants. Fluxer → Minecraft frames: received=" + received
                + ", filtered=" + filtered + ", no target=" + noTarget + ", decoded=" + decoded
                + ", invalid Opus=" + invalid + ", speech sent=" + sent + ", errors=" + audioErrors;
    }

    private JsonObject request(String method, String resource, JsonObject body) throws IOException, InterruptedException {
        return request(0,method,resource,body);
    }

    private JsonObject request(int slot, String method, String resource, JsonObject body) throws IOException, InterruptedException {
        if (closed) throw new InterruptedException();
        return sendRequest(slot,method,resource,body);
    }

    private JsonObject sendRequest(int slot, String method, String resource, JsonObject body) throws IOException, InterruptedException {
        boolean discovery = endpoints == null;
        var builder = HttpRequest.newBuilder(URI.create((discovery ? config.instance : endpoints.api()) + resource))
                .timeout(Duration.ofSeconds(15)).header("User-Agent", "SVC-VC Link/" + BotProfiles.VERSION + " (Fluxer bot)");
        if (!discovery) builder.header("Authorization", "Bot " + config.botTokens.get(slot));
        if (body != null) builder.header("Content-Type", "application/json");
        var response = http.send(builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404 && method.equals("DELETE")) return new JsonObject();
        if (response.statusCode() / 100 != 2) {
            System.err.println("[SVC-VC Link] Fluxer " + method + " failed: HTTP " + response.statusCode());
            throw new IOException();
        }
        return response.body().isBlank() ? new JsonObject() : JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private void gatewayEvent(JsonObject msg) {
        var event = text(msg, "t");
        if (!Set.of("READY","GUILD_CREATE","GUILD_SYNC","VOICE_STATE_UPDATE","GUILD_DELETE").contains(event)) return;
        var data = msg.getAsJsonObject("d");
        switch (event) {
            case "READY" -> {
                if (data.has("guilds")) data.getAsJsonArray("guilds").forEach(g -> snapshot(g.getAsJsonObject()));
            }
            case "GUILD_CREATE", "GUILD_SYNC" -> snapshot(data);
            case "GUILD_DELETE" -> { if (config.guildId.equals(text(data,"id"))) haveSnapshot = false; }
            case "VOICE_STATE_UPDATE" -> {
                if (config.guildId.equals(text(data,"guild_id"))) updateVoice(data);
            }
        }
    }

    private void snapshot(JsonObject guild) {
        if (!config.guildId.equals(text(guild,"id")) || !guild.has("voice_states") || !guild.get("voice_states").isJsonArray()) return;
        haveSnapshot = false;
        occupants.clear();
        guild.getAsJsonArray("voice_states").forEach(v -> updateVoice(v.getAsJsonObject()));
        haveSnapshot = true;
    }

    private void updateVoice(JsonObject data) {
        String user = text(data,"user_id"), channel = text(data,"channel_id");
        if (!FluxerConfig.id(user)) return;
        if (FluxerConfig.id(channel)) occupants.put(user, channel);
        else occupants.remove(user);
    }

    private void reconcile() throws IOException, InterruptedException {
        if (voice == null) {
            OpusRuntime.ensureDecoderAvailable();
            voice = FluxerGateway.Voice.load();
        }
        if (endpoints == null) endpoints = config.apiUrl.isEmpty()
                ? FluxerConfig.Endpoints.discover(request("GET","/.well-known/fluxer",null))
                : FluxerConfig.Endpoints.explicit(config.apiUrl, config.gatewayUrl);
        if (bots.stream().anyMatch(b -> b.closed || (b.user == null && System.nanoTime()-b.started > 30_000_000_000L))) {
            if (bots.stream().anyMatch(b -> b.retryAfter != 0 && b.retryAfter - System.nanoTime() > 0)) {
                state = "rate limited; waiting to reconnect";
                return;
            }
            routes = Map.of();
            bots.forEach(FluxerGateway::close);
            bots.clear();
            haveSnapshot = false;
            policies.clear();
        }
        if (bots.isEmpty()) {
            for (String token : config.botTokens.subList(0,capacity())) {
                var bot = new FluxerGateway(token, config.guildId, voice, timer, bots.isEmpty() ? this::gatewayEvent : ignored -> {});
                bots.add(bot);
                bot.connect(http, endpoints.gateway());
            }
            state = "connecting";
            return;
        }
        if (!haveSnapshot || bots.stream().anyMatch(b -> b.user == null)) { state = "waiting for guild voice state"; return; }
        for (int slot = 0; slot < bots.size(); slot++)
            profiles.schedule(endpoints.api(),config.guildId,bots.get(slot).user,config.botTokens.get(slot),true);
        var groups = sessions.groups(DiscordPresenceTracker.Platform.FLUXER);
        var assignments = identities.reconcile(sessions.members(DiscordPresenceTracker.Platform.FLUXER));
        Map<UUID,List<GroupIdentityCoordinator.Assignment>> active = new HashMap<>();
        for (var a : assignments.assignments()) active.computeIfAbsent(a.groupId(), ignored -> new ArrayList<>()).add(a);
        Map<UUID, List<DiscordPresenceTracker.Participant>> roster = new HashMap<>();
        users.keySet().retainAll(occupants.keySet());
        for (var mapping : Map.copyOf(config.channelMappings).entrySet()) {
            List<DiscordPresenceTracker.Participant> members = new ArrayList<>();
            for (var entry : Map.copyOf(occupants).entrySet()) {
                String id = entry.getKey();
                if (!entry.getValue().equals(mapping.getValue()) || bots.stream().anyMatch(b -> id.equals(b.user))) continue;
                if (!users.containsKey(id)) {
                    var member = request("GET","/guilds/" + config.guildId + "/members/" + id,null);
                    var user = member.getAsJsonObject("user");
                    String name = text(member,"nick");
                    if (name.isBlank()) name = text(user,"username");
                    users.put(id, "true".equals(text(user,"bot")) ? Optional.empty()
                            : Optional.of(new DiscordPresenceTracker.Participant("fluxer:" + id, name)));
                }
                users.get(id).ifPresent(members::add);
            }
            if (!members.isEmpty()) {
                roster.put(mapping.getKey(), List.copyOf(members));
                if (groups.containsKey(mapping.getKey())) active.putIfAbsent(mapping.getKey(), List.of());
            } else if (!active.containsKey(mapping.getKey()) && haveSnapshot && !occupants.containsValue(mapping.getValue())) {
                request("DELETE","/channels/" + mapping.getValue(),null);
                config.channelMappings.remove(mapping.getKey());
                policies.remove(mapping.getKey());
                persist();
            }
        }
        people = Map.copyOf(roster);
        Map<UUID,Route> next = new HashMap<>();
        JsonObject category = null;
        for (var entry : active.entrySet()) {
            UUID id = entry.getKey();
            var group = groups.get(id);
            if (group == null) continue;
            Set<String> access = new TreeSet<>();
            access.add(bots.getFirst().user);
            if (group.personalUser() != null) access.add(group.personalUser());
            entry.getValue().forEach(a -> access.add(bots.get(a.slot()).user));
            String policy = group.name() + "|" + group.passwordProtected() + "|" + access;
            String channel = config.channelMappings.get(id);
            if (!policy.equals(policies.get(id))) {
                if (category == null) category = request("GET","/channels/" + config.categoryId,null);
                var body = channelBody(config, group, category, access);
                if (channel == null) {
                    body.addProperty("type",2);
                    body.addProperty("parent_id",config.categoryId);
                    try {
                        if (group.personalUser() != null) {
                            var member = request("GET","/guilds/" + config.guildId + "/members/" + group.personalUser(),null);
                            var user = member.getAsJsonObject("user");
                            if (user == null || !group.personalUser().equals(text(user,"id"))
                                    || "true".equals(text(user,"bot"))) throw new IOException();
                            if (sessions.room(id) == null) continue;
                        }
                        channel = text(request("POST","/guilds/" + config.guildId + "/channels",body),"id");
                    } catch (IOException rejected) {
                        if (group.personalUser() == null) throw rejected;
                        var session = sessions.room(id);
                        if (session != null) session.failed = true;
                        continue;
                    }
                    if (!FluxerConfig.id(channel)) throw new IOException();
                    config.channelMappings.put(id,channel);
                    try { persist(); }
                    catch (IOException failure) {
                        config.channelMappings.remove(id);
                        request("DELETE","/channels/" + channel,null);
                        throw failure;
                    }
                } else request("PATCH","/channels/" + channel,body);
                policies.put(id,policy);
            }
            boolean listen = true;
            for (var a : entry.getValue()) {
                next.put(a.playerId(), new Route(id,channel,bots.get(a.slot()),listen));
                listen = false;
            }
        }
        if (closed) return;
        for (var bot : bots) {
            Route route = next.values().stream().filter(r -> r.bot == bot).findFirst().orElse(null);
            bot.assign(route == null ? null : route.channel, route != null && route.receive);
        }
        routes = Map.copyOf(next);
        state = "ready; waiting for capacity: " + assignments.unassignedPlayers();
        VoicechatIntegration.cleanupRetainedGroups();
    }

    private void updateNicknames() {
        var membership = sessions.members(DiscordPresenceTracker.Platform.FLUXER);
        for (int slot = 0; slot < bots.size(); slot++) {
            var bot = bots.get(slot);
            if (bot.user == null) continue;
            var journal = nicknames.computeIfAbsent(slot, ignored ->
                    new NicknameJournal(endpoints.api(),config.guildId,bot.user));
            String name = bot.closed || bot.handle == 0 ? null : routes.entrySet().stream()
                    .filter(e -> e.getValue().bot == bot && e.getValue().group.equals(membership.get(e.getKey())))
                    .map(e -> playerNames.get(e.getKey())).filter(Objects::nonNull).findFirst().orElse(null);
            if (name == null ? !journal.pending() : name.equals(appliedNames.get(slot))) continue;
            String endpoint = "/guilds/" + config.guildId + "/members/@me";
            try {
                if (!journal.pending()) journal.remember(text(request(slot,"GET",endpoint,null),"nick"));
                var change = new JsonObject();
                change.addProperty("nick", name == null ? journal.original() : name);
                request(slot,"PATCH",endpoint,change);
                appliedNames.put(slot,name);
                if (name == null) journal.restored();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException unavailable) { state = "nickname update failed"; }
        }
    }

    private void persist() throws IOException {
        synchronized (BridgeConfig.class) {
            var disk = FluxerConfig.load(path);
            if (closed || !disk.enabled || !config.owner.equals(disk.owner)) throw new IOException();
            disk.channelMappings = config.channelMappings;
            disk.save(path);
        }
    }

    static JsonObject channelBody(FluxerConfig cfg, VoicechatIntegration.GroupInfo group, JsonObject category, Set<String> bots) {
        if (!cfg.guildId.equals(text(category,"guild_id")) || !"4".equals(text(category,"type")))
            throw new IllegalArgumentException("Expected category in configured Fluxer guild");
        List<GroupChannelAccess.Override> inherited = new ArrayList<>();
        if (!group.passwordProtected() && category.has("permission_overwrites")) {
            for (var item : category.getAsJsonArray("permission_overwrites")) {
                var o = item.getAsJsonObject();
                inherited.add(new GroupChannelAccess.Override(o.get("id").getAsLong(),o.get("type").getAsInt()==0,
                        o.get("allow").getAsLong(),o.get("deny").getAsLong()));
            }
        }
        var overwrites = new JsonArray();
        for (var rule : GroupChannelAccess.plan(group.passwordProtected(), Long.parseLong(cfg.guildId), inherited,
                group.personalUser() == null ? cfg.privateGroupRoleIds : List.of(), bots)) {
            var o = new JsonObject();
            o.addProperty("id",Long.toString(rule.id()));
            o.addProperty("type",rule.role() ? 0 : 1);
            o.addProperty("allow",Long.toUnsignedString(rule.allow()));
            o.addProperty("deny",Long.toUnsignedString(rule.deny()));
            overwrites.add(o);
        }
        var body = new JsonObject();
        body.addProperty("name",BridgeDisplayNames.channelName(group.name(),group.id()));
        body.add("permission_overwrites",overwrites);
        return body;
    }

    Map<UUID,List<DiscordPresenceTracker.Participant>> participants() { return people; }
    boolean hasSnapshot() { return haveSnapshot && !closed; }
    boolean retain(UUID id) { return people.containsKey(id); }

    boolean ready(PersonalSession session) {
        var route = routes.get(session.player);
        return route != null && route.group.equals(session.room) && route.bot.handle != 0
                && route.channel.equals(route.bot.channel);
    }

    boolean joined(PersonalSession session) {
        var route = routes.get(session.player);
        return haveSnapshot && ready(session) && route != null && route.channel.equals(occupants.get(session.account));
    }

    void sendPersonal(PersonalSession session, byte[] opus) {
        var route = routes.get(session.player);
        if (!haveSnapshot || route == null || !route.channel.equals(occupants.get(session.account))
                || occupants.entrySet().stream().anyMatch(e -> route.channel.equals(e.getValue())
                && !e.getKey().equals(session.account) && !e.getKey().equals(route.bot.user))) return;
        send(session.player, session.room, opus);
    }

    void send(UUID player, UUID group, byte[] opus) {
        Route route = routes.get(player);
        if (closed || route == null || !route.group.equals(group) || opus == null || opus.length == 0) return;
        long handle = route.bot.handle;
        if (handle != 0 && route.channel.equals(route.bot.channel)) voice.FluxSend(handle, opus, opus.length);
    }

    synchronized void setApi(VoicechatServerApi next) {
        streams.values().forEach(FluxerPlayback::close);
        streams.clear();
        api = next;
    }

    private synchronized void drain() {
        if (api == null || closed) return;
        Set<UUID> live = new HashSet<>();
        for (Route route : routes.values()) {
            long handle = route.bot.handle;
            if (handle == 0 || !route.channel.equals(route.bot.channel)) continue;
            if (!route.receive) {
                if (voice.FluxRead(handle,packet,packet.length) < 0) route.bot.close();
                continue;
            }
            var members = people.getOrDefault(route.group,List.of());
            members.forEach(p -> live.add(VirtualDiscordRoster.memberId(route.group,p.id())));
            for (int i = 0; i < 32; i++) {
                int n = voice.FluxRead(handle,packet,packet.length);
                if (n < 0) { route.bot.close(); break; }
                if (n <= 8) break;
                received++;
                String speaker = Long.toString(ByteBuffer.wrap(packet).getLong());
                String user = "fluxer:" + speaker;
                if (!route.channel.equals(occupants.get(speaker)) || members.stream().noneMatch(p -> p.id().equals(user))) {
                    filtered++;
                    continue;
                }
                var personal = sessions.room(route.group);
                if (personal != null) {
                    System.arraycopy(packet, 8, packet, 0, n - 8);
                    personal.fluxer(speaker, packet, n - 8);
                    continue;
                }
                UUID id = VirtualDiscordRoster.memberId(route.group,user);
                var playback = streams.get(id);
                if (playback == null || playback.channel.isClosed()) {
                    if (playback != null) streams.remove(id).close();
                    var output = SvcOutput.create(api, id);
                    if (output == null) { noTarget++; continue; }
                    playback = new FluxerPlayback(output, api.createEncoder());
                    streams.put(id, playback);
                }
                var channel = playback.channel;
                channel.clearTargets();
                boolean targeted = false;
                for (var player : VoicechatIntegration.snapshot().entrySet()) {
                    if (!route.group.equals(player.getValue())) continue;
                    var connection = api.getConnectionOf(player.getKey());
                    if (connection == null || !connection.isConnected()) continue;
                    channel.addTarget(connection);
                    targeted = true;
                }
                if (!targeted) { noTarget++; playback.finish(); continue; }
                long now = System.nanoTime();
                System.arraycopy(packet, 8, packet, 0, n - 8);
                int frames = playback.accept(packet, n - 8, now);
                if (frames < 0) { invalid++; continue; }
                decoded++;
                if (frames > 0) {
                    sent += frames;
                    presence.markSpeaking(route.group,user,now);
                }
            }
        }
        long now = System.nanoTime();
        streams.entrySet().removeIf(entry -> {
            if (live.contains(entry.getKey())) {
                entry.getValue().flushIfIdle(now);
                return false;
            }
            entry.getValue().close();
            return true;
        });
    }

    @Override public void close() {
        closed = true;
        profiles.close();
        control.shutdownNow();
        audio.shutdownNow();
        timer.shutdownNow();
        bots.forEach(FluxerGateway::close);
        setApi(null);
        // Best effort on shutdown. Unconfirmed restores remain journaled for next startup.
        try {
            control.awaitTermination(1,TimeUnit.SECONDS);
            var restores = nicknames.entrySet().stream().filter(e -> e.getValue().pending())
                    .map(e -> CompletableFuture.runAsync(() -> {
                        try {
                            var body = new JsonObject();
                            body.addProperty("nick",e.getValue().original());
                            sendRequest(e.getKey(),"PATCH","/guilds/" + config.guildId + "/members/@me",body);
                            e.getValue().restored();
                        } catch (Exception unavailable) {
                            System.err.println("[SVC-VC Link] Fluxer nickname restore pending for next startup.");
                        }
                    },Thread::startVirtualThread)).toArray(CompletableFuture[]::new);
            CompletableFuture.allOf(restores).get(3,TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (TimeoutException | ExecutionException unavailable) {
            System.err.println("[SVC-VC Link] Fluxer nickname restore pending for next startup.");
        }
        http.shutdownNow();
    }
}
