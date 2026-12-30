package com.nwpu.dome.system;

import java.util.Objects;

/**
 * 服务层权限入口：负责“权限码是否允许”，数据范围由各 DAO 的会话参数落实。
 */
public final class PermissionService {

    public boolean has(UserSession session, Permission permission) {
        return session != null && permission != null && session.hasPermission(permission);
    }

    public void require(UserSession session, Permission permission) {
        Objects.requireNonNull(permission, "permission");
        if (session == null) {
            throw new AccessDeniedException("请先登录");
        }
        if (!session.hasPermission(permission)) {
            throw new AccessDeniedException("缺少权限: " + permission.code());
        }
    }

    public void requireAny(UserSession session, Permission first, Permission... rest) {
        if (session == null) {
            throw new AccessDeniedException("请先登录");
        }
        if (session.hasPermission(first)) {
            return;
        }
        if (rest != null) {
            for (Permission permission : rest) {
                if (session.hasPermission(permission)) {
                    return;
                }
            }
        }
        throw new AccessDeniedException("缺少访问权限");
    }
}
