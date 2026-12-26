package org.createvc.voicebridge;

import net.dv8tion.jda.api.Permission;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GroupChannelAccessTest {
    private static final long EVERYONE = 111111111111111111L;
    private static final String STAFF = "222222222222222222", BOT = "333333333333333333";
    private final List<GroupChannelAccess.Override> category = List.of(
            new GroupChannelAccess.Override(EVERYONE, true, GroupChannelAccess.ACCESS, 0),
            new GroupChannelAccess.Override(444444444444444444L, true, GroupChannelAccess.ACCESS, 0),
            new GroupChannelAccess.Override(555555555555555555L, false, GroupChannelAccess.ACCESS, 0));

    @Test void protectedGroupsExcludeAllInheritedHumanAllowsAndKeepStaffAndBotAccess() {
        var plan = GroupChannelAccess.plan(true, EVERYONE, category, List.of(STAFF), List.of(BOT));
        assertEquals(List.of(
                new GroupChannelAccess.Override(EVERYONE, true, 0, GroupChannelAccess.PRIVATE_DENY),
                new GroupChannelAccess.Override(Long.parseLong(STAFF), true, GroupChannelAccess.ACCESS, 0),
                new GroupChannelAccess.Override(Long.parseLong(BOT), false, GroupChannelAccess.ACCESS, 0)), plan);
    }

    @Test void noStaffRolesMeansAdministratorsAndBridgeBotsOnly() {
        var plan = GroupChannelAccess.plan(true, EVERYONE, category, List.of(), List.of(BOT));
        assertEquals(2, plan.size());
        assertEquals(0, plan.getFirst().allow());
        assertNotEquals(0, plan.getFirst().deny() & Permission.VIEW_CHANNEL.getRawValue());
        assertNotEquals(0, plan.getFirst().deny() & Permission.VOICE_CONNECT.getRawValue());
        assertThrows(IllegalArgumentException.class, () -> GroupChannelAccess.plan(true, EVERYONE, category,
                List.of(Long.toString(EVERYONE)), List.of(BOT)));
    }

    @Test void publicGroupsPreserveCategoryRoleAndIndividualPermissionsWithoutGrantingStaffExtraAccess() {
        var plan = GroupChannelAccess.plan(false, EVERYONE, category, List.of(STAFF), List.of(BOT));
        assertEquals(category, plan.subList(0, category.size()));
        assertEquals(new GroupChannelAccess.Override(Long.parseLong(BOT), false, GroupChannelAccess.ACCESS, 0), plan.getLast());
        assertTrue(plan.stream().noneMatch(o -> o.id() == Long.parseLong(STAFF)));
    }

    @Test void rebuildingPolicyRemovesOldRolesAndRestoresCategoryWhenGroupBecomesPublic() {
        var privatePlan = GroupChannelAccess.plan(true, EVERYONE, category, List.of(STAFF), List.of(BOT));
        var removed = GroupChannelAccess.plan(true, EVERYONE, category, List.of(), List.of(BOT));
        assertTrue(privatePlan.stream().anyMatch(o -> o.id() == Long.parseLong(STAFF)));
        assertTrue(removed.stream().noneMatch(o -> o.id() == Long.parseLong(STAFF)));
        var publicPlan = GroupChannelAccess.plan(false, EVERYONE, category, List.of(), List.of(BOT));
        assertEquals(category.getFirst(), publicPlan.getFirst());
    }
}
