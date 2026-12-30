package com.nwpu.dome.system;

/**
 * 配置字段、引用或唯一性校验失败。
 */
public final class ConfigValidationException extends RuntimeException {

    public ConfigValidationException(String message) {
        super(message);
    }

    public ConfigValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
