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
 * Each bot can temporarily adopt its leased Minecraft player's guild nickname.
 */
public final class DiscordBotManager implements AutoCloseable {
    private final BotProfiles profiles = new BotProfiles();
    public record AudioMetrics(long received, long sent, long dropped, int queued) {}
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "svc-vc-discord-startup");
        thread.setDaemon(true);
        return thread;
    });
    private final List<JDA> clients = new ArrayList<>();
    private final List<OpusAudioSendHandler> sendHandlers = new ArrayList<>();
    private record NicknameKey(int slot, String guildId) {}
    private final java.util.Map<NicknameKey, BotNicknameLease> nicknameLeases = new java.util.HashMap<>();
    private final java.util.Map<NicknameKey, String> assignedPlayerNames = new java.util.HashMap<>();
    private volatile boolean closed;
    private volatile java.util.function.Consumer<String> voiceStateChangeListener = guildId -> {};

    public void setVoiceStateChangeListener(java.util.function.Consumer<String> listener) {
        voiceStateChangeListener = listener;
    }

    /**
     * Starts bots asynchronously; never block the Minecraft server tick thread.
     * A failure does not print the credential or abort startup of other bots.
     */
    public CompletableFuture<Integer> start(List<String> tokens, int maxBots, String guildId) {
        if (maxBots < 1) throw new IllegalArgumentException("maxBots must be positive");
        List<String> selected = List.copyOf(tokens.subList(0, Math.min(tokens.size(), maxBots)));
        return CompletableFuture.supplyAsync(() -> {
            // Fail before gateway login if the packaged JNI library cannot load.
            NativeDaveFactory.ensureAvailable();
            OpusRuntime.ensureDecoderAvailable();
            System.out.println("[SVC-VC Link] Discord receive Opus decoder verified.");
            int started = 0;
            for (int slot = 0; slot < selected.size(); slot++) {
                int identitySlot = slot;
                String token = selected.get(slot);
                if (closed) break;
                JDA client = null;
                OpusAudioSendHandler sendHandler = new OpusAudioSendHandler();
                synchronized (clients) { sendHandlers.add(sendHandler); }
                try {
                    var daveFactory = new NativeDaveFactory();
                    client = JDABuilder.createLight(token, GatewayIntent.GUILD_VOICE_STATES, GatewayIntent.GUILD_MEMBERS)
                            .setActivity(net.dv8tion.jda.api.entities.Activity.playing("SVC-VC Link")
                                    .withState(BotProfiles.WEBSITE))
                            .setAudioModuleConfig(new AudioModuleConfig()
                                    .withDaveSessionFactory(new LDJDADaveSessionFactory(daveFactory)))
                            // JDA requires voice-state/member caching to decode individual/combined receive audio.
                            .setMemberCachePolicy(MemberCachePolicy.VOICE)
                            .enableCache(CacheFlag.VOICE_STATE)
                            .addEventListeners(new net.dv8tion.jda.api.hooks.ListenerAdapter() {
                                @Override public void onGuildJoin(net.dv8tion.jda.api.events.guild.GuildJoinEvent event) {
                                    if (!closed && guildId.equals(event.getGuild().getId()))
                                        profiles.schedule("https://discord.com/api/v10",guildId,event.getJDA().getSelfUser().getId(),token,false);
                                }
                                @Override public void onGuildVoiceUpdate(net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent event) {
                                    if (closed) return;
                                    if (event.getMember().getIdLong() == event.getJDA().getSelfUser().getIdLong()) {
                                        refreshNickname(identitySlot, event.getGuild(), event.getChannelJoined() != null);
                                    } else if (!event.getMember().getUser().isBot()) {
                                        voiceStateChangeListener.accept(event.getGuild().getId());
                                    }
                                }
                            })
                            .build();
                    client.awaitReady();
                    if (!guildId.isBlank() && client.getGuildById(guildId) != null) {
                        profiles.schedule("https://discord.com/api/v10",guildId,client.getSelfUser().getId(),token,false);
                        refreshNickname(identitySlot,client.getGuildById(guildId),false);
                    }
                    synchronized (clients) { clients.add(client); }
                    started++;
                } catch (Exception exception) {
                    // Never include exception messages here; third-party messages may include secrets.
                    synchronized (clients) { clients.add(null); }
                    System.err.println("[SVC-VC Link] Discord bot gateway initialization failed for token slot " + (slot + 1)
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
            refreshNickname(slot, guild, false);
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

    boolean inRoom(int slot, String guildId, String channelId, String onlyUser) {
        JDA client = clientAt(slot);
        if (closed || channelId == null || client == null || client.getStatus() != JDA.Status.CONNECTED) return false;
        Guild guild = client.getGuildById(guildId);
        if (guild == null || !guild.getAudioManager().isConnected()) return false;
        var channel = guild.getAudioManager().getConnectedChannel();
        if (channel == null || !channelId.equals(channel.getId())) return false;
        if (onlyUser == null) return true;
        var members = channel.getMembers();
        return members.size() == 2 && members.contains(guild.getSelfMember())
                && members.stream().anyMatch(m -> !m.getUser().isBot() && onlyUser.equals(m.getId()));
    }

    /** Guild-local only: do not rename the bot account or affect any other Discord server. */
    public void setPlayerNickname(int slot, String guildId, String playerName) {
        JDA client = clientAt(slot);
        if (closed || client == null || client.getStatus() != JDA.Status.CONNECTED) return;
        Guild guild = client.getGuildById(guildId);
        if (guild == null) return;
        synchronized (clients) {
            NicknameKey key = new NicknameKey(slot, guildId);
            if (playerName == null) assignedPlayerNames.remove(key);
            else assignedPlayerNames.put(key, playerName);
            var voiceState = guild.getSelfMember().getVoiceState();
            refreshNickname(slot, guild, voiceState != null && voiceState.getChannel() != null);
        }
    }

    private void refreshNickname(int slot, Guild guild, boolean inVoice) {
        synchronized (clients) {
            NicknameKey key = new NicknameKey(slot, guild.getId());
            String playerName = inVoice ? assignedPlayerNames.get(key) : null;
            BotNicknameLease lease = nicknameLeases.get(key);
            if (lease == null) {
                var journal = journal(guild);
                try {
                    if (journal.pending()) lease = BotNicknameLease.recover(journal.original());
                    else if (playerName != null) lease = new BotNicknameLease(guild.getSelfMember().getNickname());
                    else return;
                } catch (java.io.IOException e) {
                    System.err.println("[SVC-VC Link] Unable to read original Discord nickname.");
                    return;
                }
                nicknameLeases.put(key, lease);
            }
            queueNickname(guild, slot, lease, playerName);
        }
    }

    private static NicknameJournal journal(Guild guild) {
        return new NicknameJournal("discord",guild.getId(),guild.getSelfMember().getId());
    }

    private void queueNickname(Guild guild, int slot, BotNicknameLease lease, String playerName) {
        lease.assign(playerName).ifPresent(update -> {
            try {
                var journal = journal(guild);
                if (playerName != null) journal.remember(lease.original());
                guild.getSelfMember().getManager().setNickname(update.nickname()).queue(ignored -> {
                    if (playerName != null) return;
                    synchronized (clients) {
                        if (!lease.isCurrent(update) || closed) return;
                        try {
                            journal.restored();
                            nicknameLeases.remove(new NicknameKey(slot,guild.getId()),lease);
                        } catch (java.io.IOException e) { lease.failed(update); }
                    }
                }, failure -> {
                    lease.failed(update);
                    System.err.println("[SVC-VC Link] Nickname update failed for bot slot " + (slot + 1)
                            + "; check Change Nickname permission.");
                });
            } catch (RuntimeException | java.io.IOException exception) {
                lease.failed(update);
                System.err.println("[SVC-VC Link] Unable to request nickname update for bot slot " + (slot + 1)
                        + "; check Change Nickname permission.");
            }
        });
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

    /** On an unavailable gateway, preserve a known group's call rather than guess it empty. */
    public boolean retainGroupForDiscord(String guildId, String channelId) {
        Guild guild = coordinatorGuild(guildId);
        if (guild == null) return true;
        return DiscordChannelManager.hasHumanParticipants(guild.getVoiceChannelById(channelId));
    }

    /** Cached voice states only. Empty Optional means unavailable, not an empty call. */
    public java.util.Optional<java.util.Map<java.util.UUID, List<DiscordPresenceTracker.Participant>>> participantsForGroups(
            String guildId, java.util.Map<java.util.UUID, String> channels) {
        Guild guild = coordinatorGuild(guildId);
        // isLoaded() requires a complete guild member cache. VOICE caching is
        // intentional here; a connected coordinator already establishes readiness.
        if (guild == null) return java.util.Optional.empty();
        return java.util.Optional.of(cachedParticipants(guild, channels));
    }

    static java.util.Map<java.util.UUID, List<DiscordPresenceTracker.Participant>> cachedParticipants(
            Guild guild, java.util.Map<java.util.UUID, String> channels) {
        java.util.Map<java.util.UUID, List<DiscordPresenceTracker.Participant>> result = new java.util.HashMap<>();
        channels.forEach((groupId, channelId) -> {
            VoiceChannel channel = guild.getVoiceChannelById(channelId);
            result.put(groupId, channel == null ? List.of() : channel.getMembers().stream()
                    .filter(member -> !member.getUser().isBot())
                    .map(member -> new DiscordPresenceTracker.Participant(member.getId(), member.getEffectiveName())).toList());
        });
        return java.util.Map.copyOf(result);
    }

    public int connectedClients() {
        synchronized (clients) { return (int) clients.stream().filter(java.util.Objects::nonNull).count(); }
    }

    @Override
    public void close() {
        closed = true;
        profiles.close();
        executor.shutdownNow();
        synchronized (clients) {
            nicknameLeases.forEach((key, lease) -> {
                if (key.slot() >= clients.size()) return;
                JDA client = clients.get(key.slot());
                if (client == null || client.getStatus() != JDA.Status.CONNECTED) return;
                Guild guild = client.getGuildById(key.guildId());
                if (guild != null) queueNickname(guild, key.slot(), lease, null);
            });
            nicknameLeases.clear();
            assignedPlayerNames.clear();
            for (JDA client : clients) if (client != null) client.shutdown();
            for (OpusAudioSendHandler handler : sendHandlers) handler.clear();
            clients.clear();
            sendHandlers.clear();
        }
        try { executor.awaitTermination(3, TimeUnit.SECONDS); }
        catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
    }
}
