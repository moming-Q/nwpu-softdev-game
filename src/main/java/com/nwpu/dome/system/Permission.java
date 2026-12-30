package com.nwpu.dome.system;

/**
 * M4 使用的 RBAC 权限码（与 sys_permission.code 保持一致）。
 */
public enum Permission {
    GAME_PLAY("GAME_PLAY"),
    STATS_SELF("STATS_SELF"),
    STATS_ALL("STATS_ALL"),
    CONFIG_MANAGE("CONFIG_MANAGE"),
    USER_MANAGE("USER_MANAGE"),
    AUDIT_LOG_READ("AUDIT_LOG_READ");

    private final String code;

    Permission(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
