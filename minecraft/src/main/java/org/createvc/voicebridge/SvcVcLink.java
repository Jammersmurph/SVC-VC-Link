package org.createvc.voicebridge;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;

import java.io.IOException;
import org.createvc.voicebridge.DiscordPresenceTracker.Platform;

/** Server-only SVC bridge for Discord and Fluxer. */
public final class SvcVcLink {
    public static final String MOD_ID = "svcvclink";
    private volatile DiscordBotManager bots;
    private final PersonalSessions sessions = new PersonalSessions();
    private final PlayerCommands players = new PlayerCommands(this);
    private GroupIdentityCoordinator identities;
    private final GroupChannelPlanner channelPlanner = new GroupChannelPlanner();
    private final DiscordToMinecraftAudioBridge inboundAudio = new DiscordToMinecraftAudioBridge();
    private volatile String activeGuildId = "";
    private volatile String lastSyncFingerprint = "";
    private volatile java.util.Map<java.util.UUID, Integer> audioSlots = java.util.Map.of();
    private volatile MinecraftServer runningServer;
    private volatile java.util.Map<java.util.UUID, String> mappedChannels = java.util.Map.of();
    private final java.util.concurrent.atomic.AtomicLong discordVoiceRevision = new java.util.concurrent.atomic.AtomicLong();
    private final DiscordPresenceTracker presence = new DiscordPresenceTracker();
    private volatile FluxerBridge fluxer;
    private volatile de.maxhenkel.voicechat.api.VoicechatServerApi voiceApi;
    private static final java.nio.file.Path CONFIG_PATH = DiscordTokenConfig.path();
    private final java.util.Set<java.util.UUID> presenceBarRecipients = new java.util.HashSet<>();
    private boolean discordAvailable;
    private boolean presenceInitialized;
    private int lastPresenceWarningTick = -600;
    private final VirtualDiscordRoster virtualRoster = new VirtualDiscordRoster();
    private volatile SvcVirtualMembers virtualMemberPackets;
    private final java.util.Queue<Runnable> afterVoiceEvents = new java.util.concurrent.ConcurrentLinkedQueue<>();

    SvcVcLink() {
        VoicechatIntegration.setMembershipChangeListener(this::scheduleAutomaticSync);
        VoicechatIntegration.setMicrophonePacketListener(this::forwardMinecraftMicrophonePacket);
        VoicechatIntegration.setServerApiListener(this::onVoicechatServerApi);
        VoicechatIntegration.setGroupRetention(this::retainGroupForExternalCall);
        VoicechatIntegration.setPlayerConnectionListener(playerId -> afterVoiceEvents.add(() -> virtualRoster.invalidate(playerId)));
    }

    void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(players.tree());
        dispatcher.register(Commands.literal("svcvc").requires(ServerPlatform.ADMIN)
                .then(discordCommands())
                .then(fluxerCommands())
                .executes(context -> {
                    for (Platform platform : Platform.values()) providerHelp(context.getSource(), platform);
                    return Command.SINGLE_SUCCESS;
                }));
    }

    private LiteralArgumentBuilder<CommandSourceStack> participantCommands(Platform platform) {
        return Commands.literal("participants")
                .then(ConfigCommands.presenceSettings(platform))
                .executes(context -> participants(context.getSource(), platform))
                .then(Commands.literal("groups").requires(ServerPlatform.ADMIN).executes(context -> {
                    var groups = VoicechatIntegration.groupSnapshot();
                    var members = VoicechatIntegration.snapshot();
                    context.getSource().sendSystemMessage(Component.literal(
                            platform.label + " participants by SVC group (" + groups.size() + "):"));
                    groups.values().stream()
                            .sorted(java.util.Comparator.comparing(info -> info.id().toString()))
                            .forEach(info -> {
                                long count = members.values().stream().filter(info.id()::equals).count();
                                String line = info.id() + " | " + info.name() + " | Minecraft=" + count
                                        + " | " + platform.label + "=" + platform.select(presence.participants(info.id())).size()
                                        + " | passwordProtected=" + info.passwordProtected()
                                        + " | hidden=" + info.hidden() + " | persistent=" + info.persistent()
                                        + " | type=" + info.type();
                                context.getSource().sendSystemMessage(Component.literal(line));
                            });
                    return Command.SINGLE_SUCCESS;
                }));
    }

    private int participants(CommandSourceStack source, Platform platform)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        var groupId = VoicechatIntegration.snapshot().get(player.getUUID());
        if (groupId == null) return PlayerCommands.fail(source, "Join an SVC group to see its external participants.");
        boolean available = platform == Platform.FLUXER ? fluxer != null && fluxer.hasSnapshot()
                : bots != null && discordAvailable;
        if (!available) return PlayerCommands.fail(source, platform.label + " voice presence is unavailable.");
        var participants = platform.select(presence.participants(groupId));
        var speaking = presence.speakers(groupId, System.nanoTime());
        PlayerCommands.reply(source, platform.label + " participants in your group: " + participants.size());
        participants.forEach(person -> PlayerCommands.reply(source, "- " + person.name()
                + (speaking.contains(person) ? " (speaking)" : "")));
        return 1;
    }

    private LiteralArgumentBuilder<CommandSourceStack> fluxerCommands() {
        var setup = new FluxerCommands(CONFIG_PATH,this::reloadFluxer,
                () -> fluxer == null ? java.util.List.of() : fluxer.readyIds());
        return providerCommands(Platform.FLUXER)
                .then(setup.bots().requires(ServerPlatform.ADMIN))
                .then(setup.config().requires(ServerPlatform.ADMIN))
                .then(Commands.literal("sync").requires(ServerPlatform.ADMIN).executes(context -> {
                    var bridge = fluxer;
                    if (bridge == null) {
                        context.getSource().sendFailure(Component.literal("Fluxer is disabled."));
                        return 0;
                    }
                    bridge.requestSync();
                    context.getSource().sendSystemMessage(Component.literal("Fluxer channel synchronization requested."));
                    return 1;
                }))
                .then(Commands.literal("status").requires(ServerPlatform.ADMIN).executes(context -> {
                    context.getSource().sendSystemMessage(Component.literal(fluxer == null ? "Fluxer disabled" : fluxer.status()));
                    return 1;
                }))
                .then(Commands.literal("reload").requires(ServerPlatform.ADMIN).executes(context -> {
                    if (!reloadFluxer()) { context.getSource().sendFailure(Component.literal("Check svcvclink.json")); return 0; }
                    context.getSource().sendSystemMessage(Component.literal("Fluxer configuration reloaded."));
                    return 1;
                }));
    }

    private LiteralArgumentBuilder<CommandSourceStack> providerCommands(Platform platform) {
        return Commands.literal(platform.key)
                .executes(context -> providerHelp(context.getSource(), platform))
                .then(participantCommands(platform));
    }

    private static int providerHelp(CommandSourceStack source, Platform platform) {
        String options = "<bot | config | participants [groups | settings] | reload | status | sync>";
        source.sendSystemMessage(Component.literal("/svcvc " + platform.key + " " + options));
        return Command.SINGLE_SUCCESS;
    }

    private LiteralArgumentBuilder<CommandSourceStack> discordCommands() {
        return providerCommands(Platform.DISCORD)
                .then(BotCommands.create(this::reloadBots, () -> bots == null ? java.util.List.of() : bots.botUserIds())
                        .requires(ServerPlatform.ADMIN))
                .then(ConfigCommands.create(this::reloadBots, this::scheduleAutomaticSync).requires(ServerPlatform.ADMIN))
                .then(Commands.literal("reload").requires(ServerPlatform.ADMIN).executes(context -> {
                    if (!reloadDiscord()) {
                        context.getSource().sendFailure(Component.literal("Discord reload failed; check svcvclink.json."));
                        return 0;
                    }
                    context.getSource().sendSystemMessage(Component.literal("Discord configuration reloaded."));
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("sync").requires(ServerPlatform.ADMIN).executes(context -> {
                    try {
                        DiscordTokenConfig.Data data = DiscordTokenConfig.load();
                        var guild = bots == null ? null : bots.coordinatorGuild(data.guildId);
                        if (guild == null) {
                            context.getSource().sendFailure(Component.literal("No ready Discord bot can access the configured guild."));
                            return 0;
                        }
                        var identityState = identitySnapshot();
                        DiscordGroupSynchronizer.synchronize(guild, data, identityState,
                                sessions.groups(Platform.DISCORD),
                                bots.botUserIds(), result -> {
                                    logSyncResult("Manual", result);
                                    synchronizeBotVoiceAssignments();
                                });
                        context.getSource().sendSystemMessage(Component.literal(
                                "Discord group synchronization started. Results will be written to the server log."));
                        return Command.SINGLE_SUCCESS;
                    } catch (IOException | IllegalStateException exception) {
                        context.getSource().sendFailure(Component.literal("Unable to start Discord group synchronization; check server logs."));
                        return 0;
                    }
                }))
                .then(Commands.literal("status").requires(ServerPlatform.ADMIN).executes(context -> {
                    int count = bots == null ? 0 : bots.connectedClients();
                    GroupIdentityCoordinator.Snapshot groups = identitySnapshot();
                    int ready = bots == null ? 0 : bots.readyClients();
                    int inGuild = bots == null ? 0 : bots.guildVisibleClients(activeGuildId);
                    DiscordBotManager.AudioMetrics audio = bots == null
                            ? new DiscordBotManager.AudioMetrics(0, 0, 0, 0) : bots.audioMetrics();
                    GroupChannelPlanner.Plan channels = channelPlanner.plan(VoicechatIntegration.snapshot());
                    var inbound = inboundAudio.metrics();
                    context.getSource().sendSystemMessage(Component.literal("Discord: " + count
                                    + " gateway instances initialized, " + ready + " ready, "
                                    + inGuild + " seeing configured Discord guild, "
                                    + (bots == null ? 0 : bots.voiceConnectedClients()) + " connected to Discord voice; "
                                    + "audio frames received=" + audio.received() + ", sent=" + audio.sent()
                                    + ", dropped=" + audio.dropped() + ", queued=" + audio.queued() + "; "
                                    + "Discord-to-Minecraft frames received=" + inbound.received() + ", sent=" + inbound.sent()
                                    + ", dropped=" + inbound.dropped() + "; "
                                    + VoicechatIntegration.snapshot().size()
                                    + " Minecraft players tracked in SVC groups; "
                                    + groups.assignments().size() + " identity slots leased across "
                                    + groups.groupCount() + " groups; " + groups.unassignedPlayers()
                                    + " awaiting capacity; " + channels.create().size()
                                    + " voice channels pending provisioning (no channels created yet)."));
                    return Command.SINGLE_SUCCESS;
                }));
    }

    de.maxhenkel.voicechat.api.VoicechatServerApi voiceApi() { return voiceApi; }
    boolean hasSession(java.util.UUID player) { return sessions.get(player) != null; }
    boolean occupied(java.util.UUID group) {
        return VoicechatIntegration.snapshot().containsValue(group) || retainGroupForExternalCall(group);
    }

    int personalCommand(CommandSourceStack source, Platform platform, String action, String account)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        var id = player.getUUID();
        var current = sessions.get(id);
        if (action.equals("participants")) return participants(source, platform);
        if (action.equals("whisper")) {
            if (current == null) return PlayerCommands.fail(source, "Start a personal voice session first.");
            return PlayerCommands.reply(source, current.toggle() ? "Whispering enabled." : "Whispering disabled.");
        }
        if (action.equals("status")) return PlayerCommands.reply(source, platform.label + ": "
                + (current == null || current.platform != platform ? "no personal session."
                : (current.ready ? "join " : "preparing ") + current.name));
        if (current != null && current.platform != platform)
            return PlayerCommands.fail(source, "Stop your current microphone first: /vc " + current.platform.key + " stop");
        if (action.equals("stop")) {
            if (current == null) return PlayerCommands.fail(source, "No personal session to stop.");
            stopSession(current);
            return PlayerCommands.reply(source, "Stopped your " + platform.label + " voice session.");
        }
        if (account == null && current != null) account = current.account;
        if (!FluxerConfig.id(account) || (platform == Platform.DISCORD && account.length() < 17))
            return PlayerCommands.fail(source, "Use /vc " + platform.key + " start <your numeric " + platform.label + " user ID>.");
        var api = voiceApi;
        var connection = api == null ? null : api.getConnectionOf(id);
        if (connection == null) return PlayerCommands.fail(source, "Simple Voice Chat is unavailable.");
        if (connection.isInstalled()) return PlayerCommands.fail(source, "Use your installed Simple Voice Chat client.");
        var flux = fluxer;
        int capacity = platform == Platform.DISCORD ? (bots == null ? 0 : bots.guildVisibleClients(activeGuildId))
                : (flux == null || !flux.hasSnapshot() ? 0 : flux.capacity());
        var members = sessions.members(platform);
        members.remove(id);
        if (capacity <= members.size()) return PlayerCommands.fail(source, "No available " + platform.label + " bot.");
        if (current != null) sessions.stop(current);
        try {
            var session = new PersonalSession(sessions, api, connection, ServerPlatform.playerName(player), platform, account,
                    frame -> sendPersonal(id, platform, frame));
            sessions.add(session);
            scheduleAutomaticSync();
            return PlayerCommands.reply(source, "Preparing " + platform.label + " channel: " + session.name);
        } catch (RuntimeException | LinkageError unavailable) {
            return PlayerCommands.fail(source, "Unable to register a personal microphone with Simple Voice Chat.");
        }
    }

    private void sendPersonal(java.util.UUID player, Platform platform, byte[] frame) {
        var session = sessions.get(player);
        if (session == null || session.platform != platform) return;
        if (platform == Platform.FLUXER) {
            var flux = fluxer;
            if (flux != null) flux.sendPersonal(session, frame);
        } else {
            var manager = bots;
            int slot = audioSlots.getOrDefault(player, -1);
            if (manager != null && manager.inRoom(slot, activeGuildId, mappedChannels.get(session.room), session.account))
                manager.forwardMinecraftAudio(slot, frame);
        }
    }

    private void stopSession(PersonalSession session) {
        sessions.stop(session);
        var connection = voiceApi == null ? null : voiceApi.getConnectionOf(session.player);
        if (connection != null && !connection.isInstalled() && connection.getGroup() != null) connection.setGroup(null);
        scheduleAutomaticSync();
    }

    private void checkSessions(MinecraftServer server) {
        for (var session : sessions.all()) {
            var player = server.getPlayerList().getPlayer(session.player);
            if (player == null) { stopSession(session); continue; }
            boolean connected = session.platform == Platform.FLUXER ? fluxer != null && fluxer.ready(session)
                    : bots != null && bots.inRoom(audioSlots.getOrDefault(session.player, -1),
                            activeGuildId, mappedChannels.get(session.room), null);
            if (connected && !session.ready) {
                session.ready = true;
                session.waitingSince = System.nanoTime();
                player.sendSystemMessage(Component.literal("Join " + session.name + " on " + session.platform.label + "."));
            }
            boolean joined = connected && (session.platform == Platform.FLUXER ? fluxer.joined(session)
                    : bots.inRoom(audioSlots.getOrDefault(session.player, -1), activeGuildId,
                            mappedChannels.get(session.room), session.account));
            if (joined) session.waitingSince = System.nanoTime();
            if (session.failed || System.nanoTime() - session.waitingSince > 60_000_000_000L) {
                stopSession(session);
                player.sendSystemMessage(Component.literal("Voice session ended. Check your account ID and server membership."));
            } else if (!connected && session.platform == Platform.DISCORD && server.getTickCount() % 200 == 0) {
                discordVoiceRevision.incrementAndGet();
                scheduleAutomaticSync();
            }
        }
    }

    /** Cache-only roster polling once per second; all player messages stay on the server thread. */
    void onServerTick(MinecraftServer server) {
        // Drain a snapshot: callbacks can queue further work for the following tick.
        for (int remaining = afterVoiceEvents.size(); remaining > 0; remaining--) {
            var task = afterVoiceEvents.poll();
            if (task == null) break;
            try { task.run(); }
            catch (RuntimeException failure) {
                System.err.println("[SVC-VC Link] SVC group update failed: " + failure.getClass().getSimpleName());
            }
        }
        if (server.getTickCount() % 20 != 0) return;
        checkSessions(server);
        DiscordBotManager manager = bots;
        var flux = fluxer;
        boolean discordEnabled = BridgeConfig.settings().enabled && manager != null;
        var settings = BridgeConfig.settings();
        if (!discordEnabled && flux == null) {
            inboundAudio.updateParticipants(java.util.Map.of());
            presence.clear();
            discordAvailable = false;
            presenceInitialized = false;
            updateVirtualMembers(server, java.util.Map.of());
            clearPresenceBars(server);
            return;
        }
        var membership = VoicechatIntegration.snapshot();
        try {
            var current = discordEnabled ? manager.participantsForGroups(activeGuildId, mappedChannels)
                    : java.util.Optional.of(java.util.Map.<java.util.UUID,java.util.List<DiscordPresenceTracker.Participant>>of());
            discordAvailable = discordEnabled && current.isPresent();
            if (discordAvailable || flux != null) {
                var combined = new java.util.HashMap<>(current.orElse(java.util.Map.of()));
                inboundAudio.updateParticipants(combined);
                if (flux != null) {
                    flux.participants().forEach((group, people) -> combined.merge(group, people,
                            (left, right) -> java.util.stream.Stream.concat(left.stream(),right.stream()).toList()));
                    var names = new java.util.HashMap<java.util.UUID,String>();
                    sessions.members(Platform.FLUXER).keySet().forEach(id -> {
                        var player = server.getPlayerList().getPlayer(id);
                        if (player != null) names.put(id,ServerPlatform.playerName(player));
                    });
                    flux.playerNames = java.util.Map.copyOf(names);
                }
                var changes = presence.update(combined);
                if (presenceInitialized) {
                    for (Platform platform : Platform.values()) {
                        if (!settings.display(platform).messages) continue;
                        for (var change : changes) {
                            var joined = platform.select(change.joined());
                            var left = platform.select(change.left());
                            if (!joined.isEmpty()) sendPresenceNotice(server, membership, change.groupId(),
                                    platform.label + ": " + DiscordPresenceTracker.names(joined, 4) + " joined your group's call.");
                            if (!left.isEmpty()) sendPresenceNotice(server, membership, change.groupId(),
                                    platform.label + ": " + DiscordPresenceTracker.names(left, 4) + " left your group's call.");
                        }
                    }
                }
                presenceInitialized = true;
            }
        } catch (RuntimeException exception) {
            discordAvailable = false;
            if (server.getTickCount() - lastPresenceWarningTick >= 600) {
                lastPresenceWarningTick = server.getTickCount();
                System.err.println("[SVC-VC Link] Voice presence cache unavailable; retaining the previous roster.");
            }
        }
        updateVirtualMembers(server, membership);
        boolean showDiscord = discordEnabled && settings.display(Platform.DISCORD).actionBar;
        boolean showFluxer = flux != null && settings.display(Platform.FLUXER).actionBar;
        if (!showDiscord && !showFluxer) { clearPresenceBars(server); return; }
        java.util.Set<java.util.UUID> recipients = new java.util.HashSet<>();
        long now = System.nanoTime();
        membership.forEach((playerId, groupId) -> {
            var player = server.getPlayerList().getPlayer(playerId);
            if (player == null) return;
            var lines = new java.util.ArrayList<String>();
            for (Platform platform : Platform.values()) {
                if (!(platform == Platform.DISCORD ? showDiscord : showFluxer)) continue;
                if (platform == Platform.DISCORD ? !discordAvailable : !flux.hasSnapshot()) {
                    lines.add(platform.label + ": connection unavailable");
                    continue;
                }
                var people = platform.select(presence.participants(groupId));
                var speakers = platform.select(presence.speakers(groupId, now));
                lines.add(people.isEmpty() ? platform.label + ": no participants" : platform.label + " (" + people.size() + "): "
                        + DiscordPresenceTracker.names(people, 2)
                        + (speakers.isEmpty() ? "" : " | Speaking: " + DiscordPresenceTracker.names(speakers, 1)));
            }
            player.sendSystemMessage(Component.literal(String.join(" | ", lines)), true);
            recipients.add(playerId);
        });
        for (java.util.UUID previous : presenceBarRecipients) {
            if (!recipients.contains(previous)) {
                var player = server.getPlayerList().getPlayer(previous);
                if (player != null) player.sendSystemMessage(Component.empty(), true);
            }
        }
        presenceBarRecipients.clear();
        presenceBarRecipients.addAll(recipients);
    }

    private static void sendPresenceNotice(MinecraftServer server,
                                           java.util.Map<java.util.UUID, java.util.UUID> membership,
                                           java.util.UUID groupId, String message) {
        membership.forEach((playerId, playerGroup) -> {
            if (!groupId.equals(playerGroup)) return;
            var player = server.getPlayerList().getPlayer(playerId);
            if (player != null) player.sendSystemMessage(Component.literal(message));
        });
    }

    private void clearPresenceBars(MinecraftServer server) {
        for (java.util.UUID id : presenceBarRecipients) {
            var player = server.getPlayerList().getPlayer(id);
            if (player != null) player.sendSystemMessage(Component.empty(), true);
        }
        presenceBarRecipients.clear();
    }

    private void updateVirtualMembers(MinecraftServer server,
                                      java.util.Map<java.util.UUID, java.util.UUID> membership) {
        SvcVirtualMembers packets = virtualMemberPackets;
        if (packets == null) return;
        java.util.Set<java.util.UUID> realIds = new java.util.HashSet<>();
        server.getPlayerList().getPlayers().forEach(player -> realIds.add(player.getUUID()));
        var settings = BridgeConfig.settings();
        var visible = new java.util.HashMap<>(presence.snapshot());
        visible.replaceAll((group, people) -> people.stream().filter(p -> settings.display(p.platform()).groupList).toList());
        for (var update : virtualRoster.changes(membership, visible, realIds)) {
            var player = server.getPlayerList().getPlayer(update.recipient());
            if (player == null) { virtualRoster.forget(update.recipient()); continue; }
            try {
                var recipient = ServerPlatform.recipient(player);
                if (!packets.canSend(recipient)) continue;
                for (java.util.UUID id : update.removals()) packets.remove(recipient, id);
                for (var person : update.upserts()) packets.upsert(recipient, person);
                virtualRoster.commit(update);
            } catch (ReflectiveOperationException | RuntimeException exception) {
                if (server.getTickCount() - lastPresenceWarningTick >= 600) {
                    lastPresenceWarningTick = server.getTickCount();
                    System.err.println("[SVC-VC Link] SVC virtual-member packet update failed; will retry.");
                }
            }
        }
    }

    void onServerStarted(MinecraftServer server) {
        runningServer = server;
        // Wait for SVC to commit a cancellable group event before reading membership.
        VoicechatIntegration.setGroupEventScheduler(afterVoiceEvents::add);
        // Create the editable template even when the bridge is disabled.
        try {
            BridgeConfig.configure(CONFIG_PATH, null, null);
        } catch (IOException | RuntimeException exception) {
            System.err.println("[SVC-VC Link] Invalid svcvclink.json or legacy configuration; bridge disabled.");
            return;
        }
        if (BridgeConfig.settings().enabled) reloadBots();
        reloadFluxer();
    }

    private synchronized boolean reloadDiscord() {
        try {
            BridgeConfig.configure(CONFIG_PATH, null, null);
            return reloadBots();
        } catch (IOException | RuntimeException invalid) { return false; }
    }

    private synchronized boolean reloadFluxer() {
        try {
            var config = FluxerConfig.load(CONFIG_PATH);
            BridgeConfig.reloadPresence(CONFIG_PATH);
            if (fluxer != null) fluxer.close();
            sessions.clear(Platform.FLUXER);
            fluxer = config.enabled ? new FluxerBridge(CONFIG_PATH, config, presence, sessions) : null;
            if (fluxer != null) {
                fluxer.setApi(voiceApi);
                fluxer.start();
            }
            return true;
        } catch (IOException | RuntimeException invalid) {
            System.err.println("[SVC-VC Link] Invalid Fluxer configuration; contents hidden.");
            return false;
        }
    }


    private void onVoicechatServerApi(de.maxhenkel.voicechat.api.VoicechatServerApi api) {
        if (api == null) {
            sessions.clear(null);
            players.clear();
        }
        if (api != null) {
            if (SvcGroupPersistence.isAvailable()) System.out.println("[SVC-VC Link] SVC group persistence adapter verified.");
            else System.err.println("[SVC-VC Link] SVC group persistence adapter is unavailable; Discord-only group retention will not work.");
            try {
                virtualMemberPackets = new SvcVirtualMembers();
                System.out.println("[SVC-VC Link] SVC virtual-member packet adapter verified.");
            } catch (ReflectiveOperationException | RuntimeException exception) {
                virtualMemberPackets = null;
                System.err.println("[SVC-VC Link] SVC virtual-member packets unavailable for this version; text presence remains available.");
            }
        }
        inboundAudio.setApi(api);
        voiceApi = api;
        var flux = fluxer;
        if (flux != null) flux.setApi(api);
        if (api != null) inboundAudio.updateTargets(VoicechatIntegration.snapshot());
    }

    private void logSyncResult(String source, DiscordGroupSynchronizer.Result result) {
        System.out.println("[SVC-VC Link] " + source + " group sync: created=" + result.created()
                + ", deleted=" + result.deleted() + ", updated=" + result.updated()
                + ", skipped=" + result.skipped() + ", failed=" + result.failed());
    }

    /** Move each bot identity to the channel belonging to its currently assigned SVC group. */
    private void synchronizeBotVoiceAssignments() {
        DiscordBotManager manager = bots;
        if (manager == null) return;
        try {
            DiscordTokenConfig.Data data = DiscordTokenConfig.load();
            rememberMappedChannels(data);
            var assignments = identitySnapshot().assignments();
            java.util.Map<Integer, java.util.UUID> groupBySlot = new java.util.HashMap<>();
            java.util.Map<java.util.UUID, Integer> receiverSlotByGroup = new java.util.HashMap<>();
            for (var assignment : assignments) {
                groupBySlot.put(assignment.slot(), assignment.groupId());
                receiverSlotByGroup.merge(assignment.groupId(), assignment.slot(), Math::min);
            }
            int capacity = Math.min(data.botTokens.size(), BridgeConfig.settings().maxIdentities);
            var server = runningServer;
            if (server != null) server.execute(() -> {
                if (bots != manager || runningServer != server) return;
                java.util.Map<Integer, java.util.UUID> playerBySlot = new java.util.HashMap<>();
                assignments.forEach(assignment -> playerBySlot.put(assignment.slot(), assignment.playerId()));
                for (int slot = 0; slot < capacity; slot++) {
                    java.util.UUID playerId = playerBySlot.get(slot);
                    var player = playerId == null ? null : server.getPlayerList().getPlayer(playerId);
                    manager.setPlayerNickname(slot, data.guildId, player == null ? null : ServerPlatform.playerName(player));
                }
            });
            for (int slot = 0; slot < capacity; slot++) {
                java.util.UUID groupId = groupBySlot.get(slot);
                String channelId = groupId == null ? null : data.channelMappings.get(groupId.toString());
                if (channelId == null) {
                    manager.disconnectVoice(slot, data.guildId);
                } else {
                    if (!manager.connectToVoiceChannel(slot, data.guildId, channelId)) {
                        System.err.println("[SVC-VC Link] Could not connect Discord bot identity slot " + (slot + 1)
                                + " to its assigned group voice channel.");
                    }
                    boolean receivesGroupAudio = receiverSlotByGroup.getOrDefault(groupId, -1) == slot;
                    var personal = sessions.room(groupId);
                    manager.setReceivingHandler(slot, data.guildId, personal != null
                            ? personalReceiver(manager, slot, data.guildId, channelId, personal) : receivesGroupAudio
                            ? new DiscordAudioReceiveHandler(groupId, inboundAudio,
                                    userId -> presence.markSpeaking(groupId, userId, System.nanoTime())) : null);
                }
            }
        } catch (IOException exception) {
            System.err.println("[SVC-VC Link] Could not load channel mappings for bot voice assignment.");
        }
    }

    private static net.dv8tion.jda.api.audio.AudioReceiveHandler personalReceiver(DiscordBotManager manager,
            int slot, String guild, String channel, PersonalSession session) {
        return new net.dv8tion.jda.api.audio.AudioReceiveHandler() {
            @Override public boolean canReceiveUser() { return true; }
            @Override public void handleUserAudio(net.dv8tion.jda.api.audio.UserAudio audio) {
                if (!audio.getUser().isBot() && manager.inRoom(slot, guild, channel, session.account))
                    session.discord(audio.getUser().getId(), audio.getAudioData(1));
            }
        };
    }

    private void scheduleAutomaticSync() {
        // SVC callbacks can run on voice threads; defer Discord work away from the event callback.
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            inboundAudio.updateTargets(VoicechatIntegration.snapshot());
            VoicechatIntegration.cleanupRetainedGroups();
            synchronizeAutomatically();
        });
    }

    private void synchronizeAutomatically() {
        try {
            DiscordTokenConfig.Data data = DiscordTokenConfig.load();
            DiscordBotManager manager = bots;
            if (!BridgeConfig.settings().enabled || manager == null || data.botTokens.isEmpty()) return;
            var botIds = manager.botUserIds();
            // Do not create partially-permissioned channels while configured bot sessions are still starting.
            if (botIds.size() < Math.min(data.botTokens.size(), BridgeConfig.settings().maxIdentities)
                    || botIds.stream().anyMatch(String::isBlank)) return;
            var guild = manager.coordinatorGuild(data.guildId);
            if (guild == null) return;
            var state = identitySnapshot();
            var groups = sessions.groups(Platform.DISCORD);
            String fingerprint = data.guildId + "|" + data.categoryId + "|" + botIds + "|" + state.assignments()
                    + "|" + groups + "|" + data.privateGroupRoleIds + "|" + discordVoiceRevision.get();
            if (fingerprint.equals(lastSyncFingerprint)) return;
            DiscordGroupSynchronizer.synchronize(guild, data, state, groups, botIds, result -> {
                logSyncResult("Automatic", result);
                synchronizeBotVoiceAssignments();
                // If another membership event arrived while this sync was running, retry against the latest snapshot.
                scheduleAutomaticSync();
            });
            lastSyncFingerprint = fingerprint;
        } catch (IOException | IllegalStateException exception) {
            System.err.println("[SVC-VC Link] Automatic group synchronization could not start; check configuration and logs.");
        }
    }

    private void rememberMappedChannels(DiscordTokenConfig.Data data) {
        java.util.Map<java.util.UUID, String> channels = new java.util.HashMap<>();
        data.channelMappings.forEach((id, channel) -> channels.put(java.util.UUID.fromString(id), channel));
        mappedChannels = java.util.Map.copyOf(channels);
    }

    private boolean retainGroupForExternalCall(java.util.UUID groupId) {
        var flux = fluxer;
        if (flux != null && flux.retain(groupId)) return true;
        String channelId = mappedChannels.get(groupId);
        if (channelId == null) return false;
        DiscordBotManager manager = bots;
        return manager == null || manager.retainGroupForDiscord(activeGuildId, channelId);
    }

    private synchronized GroupIdentityCoordinator.Snapshot identitySnapshot() {
        var members = sessions.members(Platform.DISCORD);
        if (identities == null) return new GroupIdentityCoordinator.Snapshot(
                java.util.List.of(), members.size(), new java.util.HashSet<>(members.values()).size());
        GroupIdentityCoordinator.Snapshot snapshot = identities.reconcile(members);
        java.util.Map<java.util.UUID, Integer> slots = new java.util.HashMap<>();
        for (GroupIdentityCoordinator.Assignment assignment : snapshot.assignments()) {
            slots.put(assignment.playerId(), assignment.slot());
        }
        audioSlots = java.util.Map.copyOf(slots);
        return snapshot;
    }

    /** Forward the Minecraft player's already-encoded Opus frame to that player's Discord identity. */
    private void forwardMinecraftMicrophonePacket(de.maxhenkel.voicechat.api.events.MicrophonePacketEvent event) {
        var connection = event.getSenderConnection();
        if (connection == null || connection.getPlayer() == null) return;
        if (event.getPacket().isWhispering()) return;
        var player = connection.getPlayer().getUuid();
        if (hasSession(player) || connection.getGroup() == null) return;
        var flux = fluxer;
        if (flux != null && connection.getGroup() != null)
            flux.send(player, connection.getGroup().getId(), event.getPacket().getOpusEncodedData());
        Integer slot = audioSlots.get(player);
        DiscordBotManager manager = bots;
        if (slot == null || manager == null || !manager.inRoom(slot, activeGuildId,
                mappedChannels.get(connection.getGroup().getId()), null)) return;
        byte[] opus = event.getPacket().getOpusEncodedData();
        if (opus != null && opus.length > 0) manager.forwardMinecraftAudio(slot, opus);
    }

    /** Reload only after validating the new file; invalid edits leave existing bots intact. */
    private synchronized boolean reloadBots() {
        DiscordTokenConfig.Data data;
        try {
            data = DiscordTokenConfig.load();
        } catch (IOException exception) {
            System.err.println("[SVC-VC Link] Invalid Discord configuration; existing gateways retained.");
            return false;
        }
        // With Fluxer running, let the next roster tick update the combined list in place.
        if (fluxer == null) {
            presence.clear();
            discordAvailable = false;
            if (runningServer != null) {
                updateVirtualMembers(runningServer, java.util.Map.of());
                clearPresenceBars(runningServer);
            }
        }
        presenceInitialized = false;
        sessions.clear(Platform.DISCORD);
        identities = null;
        audioSlots = java.util.Map.of();
        if (!BridgeConfig.settings().enabled) {
            if (bots != null) { bots.close(); bots = null; }
            activeGuildId = "";
            return true;
        }
        if (bots != null) bots.close();
        bots = null;
        discordAvailable = false;
        rememberMappedChannels(data);
        lastSyncFingerprint = "";
        channelPlanner.clear();
        if (data.botTokens.isEmpty()) {
            System.out.println("[SVC-VC Link] No Discord bot tokens configured.");
            return true;
        }
        int capacity = Math.min(data.botTokens.size(), BridgeConfig.settings().maxIdentities);
        identities = new GroupIdentityCoordinator(capacity);
        activeGuildId = data.guildId;
        bots = new DiscordBotManager();
        bots.setVoiceStateChangeListener(guildId -> {
            if (!guildId.equals(activeGuildId)) return;
            discordVoiceRevision.incrementAndGet();
            scheduleAutomaticSync();
        });
        bots.start(data.botTokens, capacity, data.guildId).whenComplete((count, error) -> {
            if (error != null) System.err.println("[SVC-VC Link] Discord gateway startup failed.");
            else {
                System.out.println("[SVC-VC Link] Initialized " + count
                        + " ready Discord gateway instances.");
                scheduleAutomaticSync();
            }
        });
        return true;
    }

    synchronized void onServerStopping(MinecraftServer server) {
        sessions.clear(null);
        players.clear();
        runningServer = null;
        VoicechatIntegration.setGroupEventScheduler(ignored -> {});
        afterVoiceEvents.clear();
        if (fluxer != null) { fluxer.close(); fluxer = null; }
        voiceApi = null;
        if (bots != null) { bots.close(); bots = null; }
        inboundAudio.close();
        presence.clear();
        discordAvailable = false;
        clearPresenceBars(server);
        updateVirtualMembers(server, java.util.Map.of());
        virtualRoster.clear();
        virtualMemberPackets = null;
        mappedChannels = java.util.Map.of();
        channelPlanner.clear();
        if (identities != null) { identities.clear(); identities = null; }
    }
}
