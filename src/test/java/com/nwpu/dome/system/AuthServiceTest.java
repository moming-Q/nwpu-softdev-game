package com.nwpu.dome.system;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.PreparedStatement;
import java.sql.ResultSet;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthServiceTest {

    private TestDatabase testDatabase;

    @BeforeEach
    void setUp() throws Exception {
        testDatabase = TestDatabase.create();
    }

    @AfterEach
    void tearDown() throws Exception {
        testDatabase.close();
    }

    @Test
    void defaultAccountsLoginWithRbACPermissions() {
        UserSession admin = testDatabase.authService.login("admin", "admin123");
        assertEquals("ADMIN", admin.roleCode());
        assertTrue(admin.hasPermission(Permission.CONFIG_MANAGE));
        assertTrue(admin.hasPermission(Permission.STATS_ALL));
        assertTrue(admin.hasPermission(Permission.AUDIT_LOG_READ));

        UserSession player = testDatabase.authService.login("pioneer07", "123456");
        assertEquals("PLAYER", player.roleCode());
        assertTrue(player.hasPermission(Permission.STATS_SELF));
        assertTrue(player.hasPermission(Permission.GAME_PLAY));
        assertTrue(!player.hasPermission(Permission.CONFIG_MANAGE));
        assertTrue(!player.hasPermission(Permission.STATS_ALL));
    }

    @Test
    void defaultAccountsAreIdempotent() throws Exception {
        testDatabase.authService.ensureDefaultAccounts();

        try (PreparedStatement ps = testDatabase.keeper.prepareStatement(
                "SELECT COUNT(*) FROM sys_user WHERE username IN ('admin', 'pioneer07')");
             ResultSet rs = ps.executeQuery()) {
            assertTrue(rs.next());
            assertEquals(2, rs.getInt(1));
        }
    }

    @Test
    void loginFailureDoesNotRevealWhichFieldWasWrong() {
        AuthException unknown = assertThrows(AuthException.class,
                () -> testDatabase.authService.login("nobody", "SomePass1"));
        AuthException wrongPassword = assertThrows(AuthException.class,
                () -> testDatabase.authService.login("admin", "WrongPass1"));

        assertEquals("用户名或口令错误", unknown.getMessage());
        assertEquals("用户名或口令错误", wrongPassword.getMessage());
    }

    @Test
    void registrationCreatesPlayerAndLogsIn() {
        UserSession session = testDatabase.authService.register("new_player", "GoodPass123", "GoodPass123");

        assertNotNull(session);
        assertEquals("PLAYER", session.roleCode());
        assertEquals("new_player", session.username());
        assertEquals(session, testDatabase.authService.currentSession());
        assertTrue(session.hasPermission(Permission.STATS_SELF));
    }

    @Test
    void duplicateRegistrationAndWeakPasswordsAreRejected() {
        assertThrows(AuthException.class,
                () -> testDatabase.authService.register("admin", "GoodPass123", "GoodPass123"));
        assertThrows(AuthException.class,
                () -> testDatabase.authService.register("short_name", "abc", "abc"));
        assertThrows(AuthException.class,
                () -> testDatabase.authService.register("bad_name", "abcdefgh", "abcdefgh"));
        assertThrows(AuthException.class,
                () -> testDatabase.authService.register("bad name", "GoodPass123", "GoodPass123"));
    }

    @Test
    void logoutClearsCurrentSession() {
        assertNotNull(testDatabase.authService.login("pioneer07", "123456"));
        assertNotNull(testDatabase.authService.currentSession());

        testDatabase.authService.logout();

        assertNull(testDatabase.authService.currentSession());
    }

    @Test
    void permissionServiceRejectsMissingPermission() {
        UserSession player = testDatabase.player();
        PermissionService permissions = new PermissionService();

        assertDoesNotThrow(() -> permissions.require(player, Permission.GAME_PLAY));
        assertThrows(AccessDeniedException.class,
                () -> permissions.require(player, Permission.CONFIG_MANAGE));
        assertThrows(AccessDeniedException.class,
                () -> permissions.require(null, Permission.STATS_SELF));
    }
}
