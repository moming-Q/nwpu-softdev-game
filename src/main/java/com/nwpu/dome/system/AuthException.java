package com.nwpu.dome.system;

/**
 * 账户/注册/登录的领域异常，message 可直接用于界面展示。
 */
public final class AuthException extends RuntimeException {

    public AuthException(String message) {
        super(message);
    }

    public AuthException(String message, Throwable cause) {
        super(message, cause);
    }
}
