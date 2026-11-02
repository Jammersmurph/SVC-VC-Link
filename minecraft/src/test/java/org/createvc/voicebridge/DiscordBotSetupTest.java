package org.createvc.voicebridge;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DiscordBotSetupTest {
    @Test
    void buildsGuildScopedInviteWithoutAdministratorPermissionOrToken() {
        var application = DiscordBotSetup.parseResponse(200, "{\"id\":\"123456789012345678\"}");
        assertEquals("https://discord.com/oauth2/authorize?client_id=123456789012345678&scope=bot"
                        + "&permissions=372245520&guild_id=987654321098765432&disable_guild_select=true",
                application.inviteUrl("987654321098765432"));
        assertEquals(0, DiscordBotSetup.INVITE_PERMISSIONS & 8);
        assertFalse(application.inviteUrl("").contains("guild_id"));
        assertThrows(IllegalArgumentException.class, () -> application.inviteUrl("123&scope=admin"));
    }

    @Test
    void rejectsBadResponsesWithoutRevealingTheirContents() {
        String secret = "secret-sentinel-do-not-echo";
        for (int status : new int[]{401, 403, 429, 500}) {
            var error = assertThrows(IllegalArgumentException.class, () -> DiscordBotSetup.parseResponse(status, secret));
            assertFalse(error.toString().contains(secret));
        }
        for (String body : new String[]{secret, "{}", "{\"id\":\"" + secret + "\"}", "[]"}) {
            var error = assertThrows(IllegalArgumentException.class, () -> DiscordBotSetup.parseResponse(200, body));
            assertFalse(error.toString().contains(secret));
            assertNull(error.getCause());
        }
    }

    @Test
    void rejectsInvalidTokenInputBeforeMakingHttpRequests() {
        for (String token : new String[]{"", "contains spaces", "line\nbreak", "x".repeat(513)}) {
            assertTrue(DiscordBotSetup.validate(token).isCompletedExceptionally());
        }
    }
}
