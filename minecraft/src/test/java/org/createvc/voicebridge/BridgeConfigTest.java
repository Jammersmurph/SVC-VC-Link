package org.createvc.voicebridge;

import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class BridgeConfigTest {
    @TempDir Path dir;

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
