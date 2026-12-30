package com.nwpu.dome.system;

/**
 * 权限码或数据范围不足时由服务层/DAO 抛出。
 */
public final class AccessDeniedException extends RuntimeException {

    public AccessDeniedException(String message) {
        super(message);
    }
}
