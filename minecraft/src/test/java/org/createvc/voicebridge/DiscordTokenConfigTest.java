package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DiscordTokenConfigTest {
    @TempDir Path directory;

    @Test
    void addAndRemovePreserveGuildCategoryAndMappings() throws Exception {
        Path path = directory.resolve("discord.json");
        Files.writeString(path, """
                {"guildId":"123456789012345678","categoryId":"987654321098765432",
                 "botTokens":["first"],
                 "channelMappings":{"00000000-0000-0000-0000-000000000001":"111111111111111111"}}
                """);
        assertEquals(2, DiscordTokenConfig.addBotToken(path, "second"));
        DiscordTokenConfig.removeBotToken(path, 1);
        var data = DiscordTokenConfig.load(path);
        assertEquals(List.of("second"), data.botTokens);
        assertEquals("123456789012345678", data.guildId);
        assertEquals("987654321098765432", data.categoryId);
        assertEquals("111111111111111111", data.channelMappings.get("00000000-0000-0000-0000-000000000001"));
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), Files.getPosixFilePermissions(path));
        }
    }

    @Test
    void rejectedEditsLeaveFileUnchangedAndDoNotEchoTokens() throws Exception {
        Path path = directory.resolve("discord.json");
        String secret = "sentinel-token";
        DiscordTokenConfig.addBotToken(path, secret);
        String before = Files.readString(path);
        var error = assertThrows(IOException.class, () -> DiscordTokenConfig.addBotToken(path, secret));
        assertFalse(error.getMessage().contains(secret));
        assertThrows(IOException.class, () -> DiscordTokenConfig.addBotToken(path, "token with whitespace"));
        assertThrows(IOException.class, () -> DiscordTokenConfig.removeBotToken(path, 0));
        assertThrows(IOException.class, () -> DiscordTokenConfig.removeBotToken(path, 2));
        assertEquals(before, Files.readString(path));
    }

    @Test
    void enforcesCapacityAndAllowsEmptyPoolAfterLastRemoval() throws Exception {
        Path path = directory.resolve("discord.json");
        for (int i = 0; i < 30; i++) assertEquals(i + 1, DiscordTokenConfig.addBotToken(path, "token-" + i));
        assertThrows(IOException.class, () -> DiscordTokenConfig.addBotToken(path, "one-too-many"));
        for (int i = 30; i > 0; i--) DiscordTokenConfig.removeBotToken(path, i);
        assertTrue(DiscordTokenConfig.load(path).botTokens.isEmpty());
    }

    @Test
    void malformedConfigIsNeverOverwritten() throws Exception {
        Path path = directory.resolve("discord.json");
        Files.writeString(path, "not-json");
        assertThrows(IOException.class, () -> DiscordTokenConfig.addBotToken(path, "new-token"));
        assertEquals("not-json", Files.readString(path));
    }

    @Test
    void destinationEditsPreserveTokensAndClearCategoryOnGuildChange() throws Exception {
        Path path = directory.resolve("discord.json");
        DiscordTokenConfig.addBotToken(path, "keep-me");
        DiscordTokenConfig.setDestination(path, "guild", "123456789012345678");
        DiscordTokenConfig.setDestination(path, "category", "111111111111111111");
        DiscordTokenConfig.setDestination(path, "guild", "123456789012345678");
        assertEquals("111111111111111111", DiscordTokenConfig.load(path).categoryId);
        DiscordTokenConfig.setDestination(path, "guild", "987654321098765432");
        var data = DiscordTokenConfig.load(path);
        assertEquals("", data.categoryId);
        assertEquals(List.of("keep-me"), data.botTokens);
        assertThrows(IOException.class, () -> DiscordTokenConfig.setDestination(path, "guild", "invalid"));
        assertThrows(IOException.class, () -> DiscordTokenConfig.setDestination(path, "tokens", "123456789012345678"));
    }

    @Test
    void cannotOrphanOwnedChannelsByChangingDestination() throws Exception {
        Path path = directory.resolve("discord.json");
        Files.writeString(path, """
                {"guildId":"123456789012345678","categoryId":"111111111111111111",
                 "botTokens":[],"channelMappings":{"00000000-0000-0000-0000-000000000001":"222222222222222222"}}
                """);
        String before = Files.readString(path);
        assertThrows(IOException.class, () -> DiscordTokenConfig.setDestination(path, "guild", "987654321098765432"));
        assertThrows(IOException.class, () -> DiscordTokenConfig.setDestination(path, "category", "987654321098765432"));
        assertEquals(before, Files.readString(path));
    }

    @Test void privateRolesAreBackwardsCompatibleAndEditsPreserveSecretsAndOwnership() throws Exception {
        Path path = directory.resolve("discord.json");
        Files.writeString(path, """
                {"guildId":"123456789012345678","categoryId":"987654321098765432",
                 "botTokens":["keep-secret"],
                 "channelMappings":{"00000000-0000-0000-0000-000000000001":"111111111111111111"}}
                """);
        assertTrue(DiscordTokenConfig.load(path).privateGroupRoleIds.isEmpty());
        String role = "222222222222222222", other = "333333333333333333";
        DiscordTokenConfig.editPrivateRole(path, "add", role);
        DiscordTokenConfig.editPrivateRole(path, "add", role);
        DiscordTokenConfig.editPrivateRole(path, "add", other);
        assertEquals(List.of(role, other), DiscordTokenConfig.load(path).privateGroupRoleIds);
        DiscordTokenConfig.editPrivateRole(path, "remove", role);
        assertEquals(List.of(other), DiscordTokenConfig.load(path).privateGroupRoleIds);
        DiscordTokenConfig.addBotToken(path, "second-secret");
        assertEquals(List.of(other), DiscordTokenConfig.load(path).privateGroupRoleIds);
        var data = DiscordTokenConfig.load(path);
        assertEquals(List.of("keep-secret", "second-secret"), data.botTokens);
        assertEquals("987654321098765432", data.categoryId);
        assertEquals(1, data.channelMappings.size());
        String before = Files.readString(path);
        assertThrows(IOException.class, () -> DiscordTokenConfig.editPrivateRole(path, "add", "invalid"));
        assertThrows(IOException.class, () -> DiscordTokenConfig.editPrivateRole(path, "add", data.guildId));
        assertEquals(before, Files.readString(path));
        DiscordTokenConfig.editPrivateRole(path, "clear", null);
        assertTrue(DiscordTokenConfig.load(path).privateGroupRoleIds.isEmpty());
        assertEquals(data.channelMappings, DiscordTokenConfig.load(path).channelMappings);
    }

    @Test void rejectsMalformedPrivateRoleListsAndClearsRolesWhenChangingGuild() throws Exception {
        Path path = directory.resolve("discord.json");
        for (String roles : List.of("null", "[null]", "[\"bad\"]",
                "[\"222222222222222222\",\"222222222222222222\"]", "[\"123456789012345678\"]")) {
            String original = "{\"guildId\":\"123456789012345678\",\"privateGroupRoleIds\":" + roles + "}";
            Files.writeString(path, original);
            assertThrows(IOException.class, () -> DiscordTokenConfig.load(path));
            assertEquals(original, Files.readString(path));
        }
        Files.writeString(path, "{\"guildId\":\"123456789012345678\",\"privateGroupRoleIds\":[\"222222222222222222\"]}");
        DiscordTokenConfig.setDestination(path, "guild", "987654321098765432");
        assertTrue(DiscordTokenConfig.load(path).privateGroupRoleIds.isEmpty());
    }
}
