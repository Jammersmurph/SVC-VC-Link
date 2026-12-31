package org.createvc.voicebridge;

import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class BridgeConfigTest {
    @TempDir Path dir;

    @Test void participantSettingsLeaveBothProvidersUntouched() throws Exception {
        var file = dir.resolve(BridgeConfig.FILE);
        var before = BridgeConfig.read(file);
        BridgeConfig.setPresence(file, DiscordPresenceTracker.Platform.FLUXER, "actionBar", false);
        var after = BridgeConfig.read(file);
        assertFalse(BridgeConfig.settings().display(DiscordPresenceTracker.Platform.FLUXER).actionBar);
        assertTrue(BridgeConfig.settings().display(DiscordPresenceTracker.Platform.DISCORD).actionBar);
        for (String provider : List.of("discord", "fluxer"))
            assertEquals(before.get(provider), after.get(provider));
        assertThrows(IOException.class, () -> BridgeConfig.setPresence(file, DiscordPresenceTracker.Platform.DISCORD, "enabled", true));
    }

    @Test void providerLimitsDefaultToTwentyAndCanBeRaisedIndependently() throws Exception {
        var file = dir.resolve(BridgeConfig.FILE);
        var root = BridgeConfig.read(file);
        for (String provider : List.of("discord", "fluxer")) {
            var section = root.getAsJsonObject(provider);
            assertEquals(20, section.get("maxIdentities").getAsInt());
            assertTrue(section.get("_comment").getAsString().contains("large community"));
        }
        BridgeConfig.configure(file, "maxIdentities", 64);
        assertEquals(64, BridgeConfig.settings().maxIdentities);
        assertEquals(20, FluxerConfig.load(file).maxIdentities);
        FluxerConfig.edit(file, cfg -> cfg.maxIdentities = 48);
        assertEquals(48, FluxerConfig.load(file).maxIdentities);
        assertEquals(64, DiscordTokenConfig.load(file).maxIdentities);
        var saved = Files.readString(file);
        for (Number invalid : List.of(0, -1, 1.5, 4294967297L)) {
            assertThrows(IOException.class, () -> BridgeConfig.configure(file, "maxIdentities", invalid));
        }
        assertEquals(saved, Files.readString(file));
    }

    @Test void upgradeRefreshesOnlyGeneratedAdviceAndKeepsExplicitThirty() throws Exception {
        var file = dir.resolve(BridgeConfig.FILE);
        Files.writeString(file, """
                {"discord":{"maxIdentities":30,"_comment":"Leave maxIdentities at 30 unless you run a large server with a large community. Each active bot uses a separate connection."},
                 "fluxer":{"maxIdentities":30,"_comment":"Custom note"}}
                """);
        BridgeConfig.configure(file, null, null);
        var root = BridgeConfig.read(file);
        assertEquals(30, DiscordTokenConfig.load(file).maxIdentities);
        assertEquals(30, FluxerConfig.load(file).maxIdentities);
        assertEquals(BridgeConfig.CAPACITY_NOTE, root.getAsJsonObject("discord").get("_comment").getAsString());
        assertEquals("Custom note", root.getAsJsonObject("fluxer").get("_comment").getAsString());
    }

    @Test void upgradeAddsAdviceWithoutResettingExistingLimitsOrTokens() throws Exception {
        var file = dir.resolve(BridgeConfig.FILE);
        Files.writeString(file, """
                {"discord":{"maxIdentities":8,"botTokens":["first"]},
                 "fluxer":{"botTokens":["second"]}}
                """);
        BridgeConfig.configure(file, null, null);
        var root = BridgeConfig.read(file);
        assertEquals(8, DiscordTokenConfig.load(file).maxIdentities);
        assertEquals(20, FluxerConfig.load(file).maxIdentities);
        assertEquals(List.of("first"), DiscordTokenConfig.load(file).botTokens);
        assertEquals(List.of("second"), FluxerConfig.load(file).botTokens);
        for (String provider : List.of("discord", "fluxer"))
            assertTrue(root.getAsJsonObject(provider).has("_comment"));
    }

    @Test void importsOnceAndPreservesBothProvidersDuringEdits() throws Exception {
        var file = dir.resolve(BridgeConfig.FILE);
        Path old = dir.resolve("svcdvclink-discord.json");
        String discord = "{\"botTokens\":[\"discord-test\"]}";
        Files.writeString(old,discord);
        Files.writeString(dir.resolve("svcdvclink-server.toml"),"""
                enabled = true
                maxIdentities = 7 # custom
                discordPresenceActionBar = false
                """);
        Files.writeString(dir.resolve("svcdvclink-fluxer.json"),"""
                {"instance":"https://chat.example.org","botTokens":["fluxer-test"],
                 "enabled":true,"guildId":"123","categoryId":"456"}
                """);
        BridgeConfig.configure(file,null,null);
        assertTrue(BridgeConfig.settings().enabled);
        assertEquals(7,BridgeConfig.settings().maxIdentities);
        assertFalse(BridgeConfig.settings().actionBar);
        DiscordTokenConfig.addBotToken(file,"second");
        var flux = FluxerConfig.load(file);
        assertEquals(List.of("fluxer-test"),flux.botTokens);
        assertEquals("https://chat.example.org",flux.instance);
        flux.channelMappings.put(java.util.UUID.randomUUID(),"987");
        flux.save(file);
        BridgeConfig.configure(file,"enabled",false);
        assertFalse(DiscordTokenConfig.load(file).enabled);
        assertTrue(FluxerConfig.load(file).enabled);
        assertEquals(flux.channelMappings,FluxerConfig.load(file).channelMappings);
        assertEquals(List.of("discord-test","second"),DiscordTokenConfig.load(file).botTokens);
        assertEquals(discord,Files.readString(old));
    }

    @Test void failedMigrationDoesNotReplaceCredentials() throws Exception {
        Path file = dir.resolve(BridgeConfig.FILE);
        Path legacy = dir.resolve("svcdvclink-fluxer.json");
        Files.writeString(legacy,"{invalid");
        assertThrows(IOException.class, () -> BridgeConfig.read(file));
        assertTrue(Files.notExists(file));
        assertEquals("{invalid",Files.readString(legacy));
    }
}
