package com.nwpu.dome.system;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;

/**
 * 基于 JDK 自带 PBKDF2WithHmacSHA256 的口令哈希器。
 *
 * <p>每个用户使用独立随机盐；校验使用 {@link MessageDigest#isEqual(byte[], byte[])}
 * 做恒定时间比较，避免“先比前几字节”带来的时间侧信道。</p>
 */
public final class PasswordHasher {

    public static final int ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final int KEY_BYTES = KEY_BITS / 8;

    private final SecureRandom secureRandom;

    public PasswordHasher() {
        this(new SecureRandom());
    }

    PasswordHasher(SecureRandom secureRandom) {
        this.secureRandom = Objects.requireNonNull(secureRandom, "secureRandom");
    }

    /**
     * 为新用户生成随机盐并计算口令哈希。
     */
    public HashedPassword hash(String password) {
        Objects.requireNonNull(password, "password");
        byte[] salt = new byte[SALT_BYTES];
        secureRandom.nextBytes(salt);
        byte[] derived = derive(password, salt);
        return new HashedPassword(
                Base64.getEncoder().encodeToString(derived),
                Base64.getEncoder().encodeToString(salt)
        );
    }

    /**
     * 校验明文口令。格式损坏时返回 false，不向界面泄露内部解析信息。
     */
    public boolean verify(String password, String storedHash, String storedSalt) {
        if (password == null || storedHash == null || storedSalt == null) {
            return false;
        }
        try {
            byte[] expected = Base64.getDecoder().decode(storedHash);
            byte[] salt = Base64.getDecoder().decode(storedSalt);
            if (expected.length != KEY_BYTES) {
                return false;
            }
            byte[] actual = derive(password, salt);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    byte[] derive(String password, byte[] salt) {
        char[] chars = password.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, ITERATIONS, KEY_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return factory.generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("当前 JDK 不支持 PBKDF2WithHmacSHA256", ex);
        } finally {
            spec.clearPassword();
            Arrays.fill(chars, '\0');
        }
    }

    /**
     * 哈希结果；salt 与 hash 都是 Base64 文本，可直接写入 sys_user。
     */
    public record HashedPassword(String hash, String salt) {
    }
}
