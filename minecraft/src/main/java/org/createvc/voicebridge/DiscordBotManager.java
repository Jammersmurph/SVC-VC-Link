package org.createvc.voicebridge;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.audio.AudioModuleConfig;
import net.dv8tion.jda.api.audio.AudioReceiveHandler;
import moe.kyokobot.libdave.NativeDaveFactory;
import moe.kyokobot.libdave.jda.LDJDADaveSessionFactory;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.MemberCachePolicy;
import net.dv8tion.jda.api.utils.cache.CacheFlag;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Discord gateway and per-identity voice-connection lifecycle owned by the Minecraft server.
 * Voice connections are currently silent; audio transport and profile updates are separate milestones.
 */
public final class DiscordBotManager implements AutoCloseable {
    public record AudioMetrics(long received, long sent, long dropped, int queued) {}
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "svc-dvc-discord-startup");
        thread.setDaemon(true);
        return thread;
    });
    private final List<JDA> clients = new ArrayList<>();
    private final List<OpusAudioSendHandler> sendHandlers = new ArrayList<>();
    private volatile boolean closed;

    /**
     * Starts bots asynchronously; never block the Minecraft server tick thread.
     * A failure does not print the credential or abort startup of other bots.
     */
    public CompletableFuture<Integer> start(List<String> tokens, int maxBots) {
        if (maxBots < 1 || maxBots > 30) throw new IllegalArgumentException("maxBots must be 1–30");
        List<String> selected = List.copyOf(tokens.subList(0, Math.min(tokens.size(), maxBots)));
        return CompletableFuture.supplyAsync(() -> {
            // Fail before gateway login if the packaged JNI library cannot load.
            NativeDaveFactory.ensureAvailable();
            int started = 0;
            for (int slot = 0; slot < selected.size(); slot++) {
                String token = selected.get(slot);
                if (closed) break;
                JDA client = null;
                OpusAudioSendHandler sendHandler = new OpusAudioSendHandler();
                synchronized (clients) { sendHandlers.add(sendHandler); }
                try {
                    var daveFactory = new NativeDaveFactory();
                    client = JDABuilder.createLight(token, GatewayIntent.GUILD_VOICE_STATES, GatewayIntent.GUILD_MEMBERS)
                            .setAudioModuleConfig(new AudioModuleConfig()
                                    .withDaveSessionFactory(new LDJDADaveSessionFactory(daveFactory)))
                            // JDA requires voice-state/member caching to decode individual/combined receive audio.
                            .setMemberCachePolicy(MemberCachePolicy.VOICE)
                            .enableCache(CacheFlag.VOICE_STATE)
                            .build();
                    client.awaitReady();
                    synchronized (clients) { clients.add(client); }
                    started++;
                } catch (Exception exception) {
                    // Never include exception messages here; third-party messages may include secrets.
                    synchronized (clients) { clients.add(null); }
                    System.err.println("[SVC-DVC-Link] Discord bot gateway initialization failed for token slot " + (slot + 1)
                            + " (" + exception.getClass().getSimpleName() + ")");
                }
            }
            return started;
        }, executor);
    }

    /** Discord bot account IDs in stable token-slot order. */
    public List<String> botUserIds() {
        synchronized (clients) {
            return clients.stream().map(client -> client == null || client.getStatus() != JDA.Status.CONNECTED
                    ? "" : client.getSelfUser().getId()).toList();
        }
    }

    /** Connect one leased player identity to its group voice channel. */
    public boolean connectToVoiceChannel(int slot, String guildId, String channelId) {
        JDA client = clientAt(slot);
        if (client == null || client.getStatus() != JDA.Status.CONNECTED) return false;
        Guild guild = client.getGuildById(guildId);
        if (guild == null) return false;
        VoiceChannel channel = guild.getVoiceChannelById(channelId);
        if (channel == null) return false;
        var audio = guild.getAudioManager();
        OpusAudioSendHandler handler;
        synchronized (clients) {
            handler = slot < sendHandlers.size() ? sendHandlers.get(slot) : null;
        }
        if (handler == null) return false;
        audio.setSendingHandler(handler);
        if (audio.getConnectedChannel() != null && audio.getConnectedChannel().getId().equals(channelId)) return true;
        handler.clear();
        audio.openAudioConnection(channel);
        return true;
    }

    /** Install or remove the receive handler for the bot selected to relay its group's Discord audio. */
    public boolean setReceivingHandler(int slot, String guildId, AudioReceiveHandler handler) {
        JDA client = clientAt(slot);
        if (client == null || client.getStatus() != JDA.Status.CONNECTED) return false;
        Guild guild = client.getGuildById(guildId);
        if (guild == null) return false;
        guild.getAudioManager().setReceivingHandler(handler);
        return true;
    }

    /** Disconnect a player identity when its Minecraft player leaves every SVC group. */
    public void disconnectVoice(int slot, String guildId) {
        JDA client = clientAt(slot);
        if (client == null || client.getStatus() != JDA.Status.CONNECTED) return;
        Guild guild = client.getGuildById(guildId);
        if (guild != null) {
            guild.getAudioManager().setReceivingHandler(null);
            guild.getAudioManager().closeAudioConnection();
            synchronized (clients) {
                if (slot >= 0 && slot < sendHandlers.size()) sendHandlers.get(slot).clear();
            }
        }
    }

    /** Enqueue one player's pre-encoded SVC frame for that player's Discord bot identity. */
    public void forwardMinecraftAudio(int slot, byte[] opusFrame) {
        OpusAudioSendHandler handler;
        synchronized (clients) {
            handler = slot < 0 || slot >= sendHandlers.size() ? null : sendHandlers.get(slot);
        }
        if (handler != null) handler.offer(opusFrame);
    }

    private JDA clientAt(int slot) {
        synchronized (clients) {
            return slot < 0 || slot >= clients.size() ? null : clients.get(slot);
        }
    }

    public AudioMetrics audioMetrics() {
        synchronized (clients) {
            long received = 0, sent = 0, dropped = 0;
            int queued = 0;
            for (OpusAudioSendHandler handler : sendHandlers) {
                received += handler.receivedFrames();
                sent += handler.sentFrames();
                dropped += handler.droppedFrames();
                queued += handler.queuedFrames();
            }
            return new AudioMetrics(received, sent, dropped, queued);
        }
    }

    public int voiceConnectedClients() {
        synchronized (clients) {
            return (int) clients.stream().filter(java.util.Objects::nonNull)
                    .filter(client -> client.getGuilds().stream()
                            .anyMatch(guild -> guild.getAudioManager().isConnected())).count();
        }
    }

    /** READY means the Discord gateway completed authentication and initial synchronization. */
    public int readyClients() {
        synchronized (clients) {
            return (int) clients.stream().filter(client -> client != null && client.getStatus() == JDA.Status.CONNECTED).count();
        }
    }

    /** Count READY clients that can see the configured guild, without making any changes. */
    public int guildVisibleClients(String guildId) {
        if (guildId == null || !guildId.matches("[0-9]{17,20}")) return 0;
        synchronized (clients) {
            return (int) clients.stream().filter(client ->
                    client != null && client.getStatus() == JDA.Status.CONNECTED && client.getGuildById(guildId) != null).count();
        }
    }

    /** Returns the first ready bot's guild as the single channel-management identity. */
    public Guild coordinatorGuild(String guildId) {
        if (guildId == null || !guildId.matches("[0-9]{17,20}")) return null;
        synchronized (clients) {
            return clients.stream()
                    .filter(client -> client != null && client.getStatus() == JDA.Status.CONNECTED)
                    .map(client -> client.getGuildById(guildId))
                    .filter(java.util.Objects::nonNull)
                    .findFirst().orElse(null);
        }
    }

    public int connectedClients() {
        synchronized (clients) { return (int) clients.stream().filter(java.util.Objects::nonNull).count(); }
    }

    @Override
    public void close() {
        closed = true;
        executor.shutdownNow();
        synchronized (clients) {
            for (JDA client : clients) if (client != null) client.shutdown();
            for (OpusAudioSendHandler handler : sendHandlers) handler.clear();
            clients.clear();
            sendHandlers.clear();
        }
        try { executor.awaitTermination(3, TimeUnit.SECONDS); }
        catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
    }
}
