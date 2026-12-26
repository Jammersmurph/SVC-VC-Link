package org.createvc.voicebridge;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BotProfilesTest {
    @Test void profileRepairsAreIndependentOfNicknameAndVoice() {
        var member = new JsonObject();
        var profile = new JsonObject();
        member.addProperty("nick","MinecraftPlayer");
        var initial = BotProfiles.changes(member,profile,"","image");
        assertEquals(java.util.Set.of("avatar","bio"),initial.keySet());
        member.addProperty("avatar","stored");
        profile.addProperty("bio",BotProfiles.BIO);
        assertEquals(0,BotProfiles.changes(member,profile,"stored","image").size());
        member.addProperty("avatar","different");
        assertEquals(java.util.Set.of("avatar"),BotProfiles.changes(member,profile,"stored","image").keySet());
        member.addProperty("avatar","stored");
        profile.addProperty("bio","changed");
        assertEquals(java.util.Set.of("bio"),BotProfiles.changes(member,profile,"stored","image").keySet());
        assertEquals("MinecraftPlayer",member.get("nick").getAsString());
    }

    @Test void bundledAvatarIsSquareAndBioFitsMemberLimit() throws Exception {
        try (var stream = BotProfiles.class.getResourceAsStream("/svcvc.png")) {
            assertNotNull(stream);
            var image = javax.imageio.ImageIO.read(stream);
            assertEquals(256,image.getWidth());
            assertEquals(image.getWidth(),image.getHeight());
        }
        assertTrue(BotProfiles.BIO.length() <= 190);
    }
}
