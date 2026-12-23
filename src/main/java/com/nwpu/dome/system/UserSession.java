package com.nwpu.dome.system;

import com.nwpu.dome.api.GameMode;

import java.util.Objects;
import java.util.Set;

/**
 * 登录后的只读会话快照。权限集合来自 sys_role_permission，一旦创建就不再被界面修改。
 */
public record UserSession(
        int userId,
        String username,
        String roleCode,
        String roleName,
        Set<String> permissions
) {
    public UserSession {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(roleCode, "roleCode");
        Objects.requireNonNull(roleName, "roleName");
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    }

    public boolean hasPermission(Permission permission) {
        return permission != null && permissions.contains(permission.code());
    }

    public boolean hasPermission(String permissionCode) {
        return permissionCode != null && permissions.contains(permissionCode);
    }

    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(roleCode);
    }

    public boolean canViewAllStats() {
        return hasPermission(Permission.STATS_ALL);
    }

    public boolean canPlay() {
        return hasPermission(Permission.GAME_PLAY);
    }

    public static boolean isValidMode(GameMode mode) {
        return mode != null && mode != GameMode.REPLAY && mode != GameMode.LAN_COOP_RESERVED;
    }
}
