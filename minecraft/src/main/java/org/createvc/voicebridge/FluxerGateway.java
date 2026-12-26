package org.createvc.voicebridge;

import com.google.gson.*;
import com.sun.jna.Library;
import com.sun.jna.Native;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One gateway and microphone per Minecraft identity. Media joins never block the gateway. */
final class FluxerGateway implements WebSocket.Listener, AutoCloseable {
    interface Voice extends Library {
        long FluxJoin(String url, String token, String key, int receive);
        void FluxSend(long handle, byte[] opus, int length);
        int FluxRead(long handle, byte[] destination, int capacity);
        void FluxClose(long handle);

        static Voice load() throws java.io.IOException {
            return FluxerGateway.transport();
        }
    }

    private static Voice loaded;
    private static synchronized Voice transport() throws java.io.IOException {
        if (loaded == null) {
            var lib = Native.extractFromResourcePath("/linux-x86-64/libfluxvoice.so", Voice.class.getClassLoader());
            loaded = Native.load(lib.getAbsolutePath(), Voice.class);
        }
        return loaded;
    }

    private final String token, guild;
    private final Voice voice;
    private final ScheduledExecutorService timer;
    private final Consumer<JsonObject> events;
    private final StringBuilder fragments = new StringBuilder();
    private ScheduledFuture<?> heartbeat;
    private WebSocket socket;
    private long sequence = -1, generation, requested;
    private boolean awaitingAck, receive;
    private String connection;
    volatile String user, channel;
    volatile long handle;
    volatile boolean closed;
    volatile long retryAfter;
    final long started = System.nanoTime();

    FluxerGateway(String token, String guild, Voice voice, ScheduledExecutorService timer, Consumer<JsonObject> events) {
        this.token = token;
        this.guild = guild;
        this.voice = voice;
        this.timer = timer;
        this.events = events;
    }

    void connect(HttpClient client, URI gateway) {
        client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10)).buildAsync(gateway, this)
                .exceptionally(error -> { close(); return null; });
    }

    @Override public synchronized void onOpen(WebSocket ws) {
        if (closed) { ws.abort(); return; }
        socket = ws;
        ws.request(1);
    }

    @Override public synchronized CompletionStage<?> onText(WebSocket ws, CharSequence part, boolean last) {
        if (closed) return null;
        try {
            if (fragments.length() + part.length() > 16_777_216) throw new IllegalArgumentException();
            fragments.append(part);
            if (last) {
                var msg = JsonParser.parseString(fragments.toString()).getAsJsonObject();
                fragments.setLength(0);
                dispatch(msg);
            }
            ws.request(1);
        } catch (RuntimeException invalid) { close(); }
        return null;
    }

    private void dispatch(JsonObject msg) {
        if (msg.has("s") && !msg.get("s").isJsonNull()) sequence = msg.get("s").getAsLong();
        switch (msg.get("op").getAsInt()) {
            case 10 -> {
                int interval = msg.getAsJsonObject("d").get("heartbeat_interval").getAsInt();
                heartbeat = timer.scheduleAtFixedRate(this::beat, interval, interval, TimeUnit.MILLISECONDS);
                send(2, Map.of("token", token, "properties", Map.of("os", "linux", "browser", "svc-vc-link", "device", "server")));
            }
            case 1 -> send(1, sequence < 0 ? null : sequence);
            case 11 -> awaitingAck = false;
            case 7, 9 -> close();
            case 0 -> {
                String event = msg.get("t").getAsString();
                if ("RATE_LIMITED".equals(event)) {
                    retryAfter = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
                    System.err.println("[SVC-VC Link] Fluxer rate limited the gateway; pausing retries for one minute.");
                    close();
                    return;
                }
                if ("READY".equals(event)) user = msg.getAsJsonObject("d").getAsJsonObject("user").get("id").getAsString();
                if ("VOICE_SERVER_UPDATE".equals(event)) grant(msg.getAsJsonObject("d"));
                events.accept(msg);
            }
        }
    }

    private synchronized void beat() {
        if (closed || awaitingAck) { close(); return; }
        awaitingAck = true;
        send(1, sequence < 0 ? null : sequence);
    }

    private CompletableFuture<WebSocket> writes = CompletableFuture.completedFuture(null);
    private void send(int op, Object data) {
        var msg = new JsonObject();
        msg.addProperty("op", op);
        msg.add("d", new GsonBuilder().serializeNulls().create().toJsonTree(data));
        writes = writes.thenCompose(ignored -> socket.sendText(msg.toString(), true));
        writes.exceptionally(error -> { close(); return null; });
    }

    synchronized void assign(String target, boolean listen) {
        if (closed || user == null) return;
        if (Objects.equals(channel, target) && (target == null || (receive == listen
                && (handle != 0 || System.nanoTime() - requested < TimeUnit.SECONDS.toNanos(30))))) return;
        generation++;
        if (handle != 0) voice.FluxClose(handle);
        handle = 0;
        if (channel != null) {
            Map<String,Object> leave = new HashMap<>();
            leave.put("guild_id", guild);
            leave.put("channel_id", null);
            if (connection != null) leave.put("connection_id", connection);
            send(4, leave);
        }
        connection = null;
        channel = target;
        receive = listen;
        requested = System.nanoTime();
        if (target != null) send(4, Map.of("guild_id", guild, "channel_id", target, "self_mute", false, "self_deaf", !listen));
    }

    static String text(JsonObject obj, String key) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : "";
    }

    static String mediaUrl(String endpoint) {
        // LiveKit accepts HTTPS origins as well as WSS. Keep reverse-proxy paths intact.
        return FluxerConfig.secure(endpoint.replaceFirst("(?i)^https://","wss://"),"wss").toString();
    }

    private void grant(JsonObject data) {
        if (channel == null || !channel.equals(text(data, "channel_id"))
                || (data.has("guild_id") && !guild.equals(text(data, "guild_id")))) return;
        if ("true".equals(text(data, "p2p"))) {
            System.err.println("[SVC-VC Link] Fluxer requires LiveKit voice; P2P rooms are unsupported.");
            return;
        }
        String url;
        try {
            url = mediaUrl(text(data, "endpoint"));
        } catch (IllegalArgumentException invalid) {
            System.err.println("[SVC-VC Link] Fluxer supplied an invalid voice endpoint; expected HTTPS or WSS.");
            return;
        }
        connection = text(data, "connection_id");
        long ticket = ++generation;
        int subscribe = receive ? 1 : 0;
        Thread.startVirtualThread(() -> {
            long joined = voice.FluxJoin(url, text(data,"token"), text(data,"e2ee_key"), subscribe);
            synchronized (this) {
                if (closed || ticket != generation) { if (joined != 0) voice.FluxClose(joined); return; }
                if (handle != 0) voice.FluxClose(handle);
                handle = joined;
                if (joined == 0) System.err.println("[SVC-VC Link] LiveKit join failed; check Fluxer voice permissions and endpoint.");
            }
        });
    }

    @Override public void onError(WebSocket ws, Throwable error) { close(); }
    @Override public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
        if (status == 4008) retryAfter = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        close();
        return null;
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (heartbeat != null) heartbeat.cancel(false);
        if (socket != null) socket.abort();
        if (handle != 0) voice.FluxClose(handle);
        handle = 0;
    }
}
