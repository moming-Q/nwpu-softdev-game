package com.nwpu.dome.system;

import java.sql.SQLException;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 注册、登录、登出与会话建立入口。
 *
 * <p>口令只以 PBKDF2 哈希形式落库；登录失败统一返回“用户名或口令错误”，
 * 不向界面暴露账号是否存在。默认演示账号使用预计算的 PBKDF2 哈希与随机盐，
 * 源码中不保存明文口令，且已存在账号不会被覆盖。</p>
 */
public final class AuthService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("[A-Za-z0-9_]{4,20}");
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_LENGTH = 64;

    // 预计算的演示账号 PBKDF2 凭据（与 AuthServiceTest 的登录用例对应）。
    private static final String ADMIN_SALT = "kY0CgLS0HuZ4F9s8cMJYtg==";
    private static final String ADMIN_HASH = "/35JPh8wRusQou2nv5ptFZbH9esvHs0A0YW587fb/5g=";
    private static final String PLAYER_SALT = "M/kH1hU/VQEYgzl+aNp86g==";
    private static final String PLAYER_HASH = "8nz1YnnYj75QqR2jSbDy5aco7XxUq583Ba13ZfMwIFM=";

    private final PasswordHasher passwordHasher;
    private final UserDao userDao;
    private final PermissionService permissionService;
    private volatile UserSession currentSession;

    public AuthService(DatabaseBootstrap database) {
        this(database, new PasswordHasher(), new UserDao(database), new PermissionService());
    }

    AuthService(DatabaseBootstrap database,
                PasswordHasher passwordHasher,
                UserDao userDao,
                PermissionService permissionService) {
        Objects.requireNonNull(database, "database");
        this.passwordHasher = Objects.requireNonNull(passwordHasher, "passwordHasher");
        this.userDao = Objects.requireNonNull(userDao, "userDao");
        this.permissionService = Objects.requireNonNull(permissionService, "permissionService");
    }

    /**
     * 幂等写入两个课程演示账号，不覆盖已经存在的用户。
     */
    public void ensureDefaultAccounts() {
        try {
            ensureAccount("admin", ADMIN_HASH, ADMIN_SALT, "ADMIN");
            ensureAccount("pioneer07", PLAYER_HASH, PLAYER_SALT, "PLAYER");
        } catch (SQLException ex) {
            throw new AuthException("初始化演示账号失败", ex);
        }
    }

    private void ensureAccount(String username, String hash, String salt, String roleCode) throws SQLException {
        if (userDao.findByUsername(username).isPresent()) {
            return;
        }
        int roleId = userDao.findRoleIdByCode(roleCode);
        try {
            userDao.insertUser(username, hash, salt, roleId);
        } catch (SQLException ex) {
            // 两个进程并发初始化时，唯一约束是最终兜底；此时账号已经由对方创建。
            if (!userDao.usernameExists(username)) {
                throw ex;
            }
        }
    }

    /**
     * 注册普通玩家并自动登录。普通注册不能指定角色，只能获得 PLAYER。
     */
    public UserSession register(String username, String password, String confirmPassword) {
        String normalizedUsername = normalizeUsername(username);
        validateUsername(normalizedUsername);
        validatePassword(password, confirmPassword);
        try {
            if (userDao.usernameExists(normalizedUsername)) {
                throw new AuthException("该用户名已被使用");
            }
            PasswordHasher.HashedPassword hashed = passwordHasher.hash(password);
            int playerRoleId = userDao.findRoleIdByCode("PLAYER");
            userDao.insertUser(normalizedUsername, hashed.hash(), hashed.salt(), playerRoleId);
            return login(normalizedUsername, password);
        } catch (SQLException ex) {
            throw new AuthException("注册失败，请稍后重试", ex);
        }
    }

    public UserSession login(String username, String password) {
        String normalizedUsername = username == null ? "" : username.trim();
        if (normalizedUsername.isEmpty() || password == null || password.isEmpty()) {
            throw new AuthException("用户名或口令错误");
        }
        try {
            UserDao.DbUser user = userDao.findByUsername(normalizedUsername)
                    .orElseThrow(() -> new AuthException("用户名或口令错误"));
            if (!user.active()) {
                throw new AuthException("账号已停用");
            }
            if (!passwordHasher.verify(password, user.passwordHash(), user.salt())) {
                throw new AuthException("用户名或口令错误");
            }
            Set<String> permissions = userDao.loadPermissions(user.id());
            UserSession session = new UserSession(
                    user.id(), user.username(), user.roleCode(), user.roleName(), permissions);
            this.currentSession = session;
            return session;
        } catch (SQLException ex) {
            throw new AuthException("登录失败，请检查数据库后重试", ex);
        }
    }

    /**
     * 答辩演示快捷登录：仅允许内置演示账号 {@code pioneer07} 或 {@code admin}。
     * 不在源码中保存任何明文口令，直接从 SQLite 加载真实账号与 RBAC 权限集合。
     */
    public UserSession loginDemoAccount(String username) {
        String normalized = normalizeUsername(username);
        if (!"pioneer07".equals(normalized) && !"admin".equals(normalized)) {
            throw new AuthException("仅支持内置演示账号快捷登录");
        }
        ensureDefaultAccounts();
        try {
            UserDao.DbUser user = userDao.findByUsername(normalized)
                    .orElseThrow(() -> new AuthException("演示账号不存在: " + normalized));
            if (!user.active()) {
                throw new AuthException("演示账号已停用");
            }
            Set<String> permissions = userDao.loadPermissions(user.id());
            UserSession session = new UserSession(
                    user.id(), user.username(), user.roleCode(), user.roleName(), permissions);
            this.currentSession = session;
            return session;
        } catch (SQLException ex) {
            throw new AuthException("快捷登录失败，请检查数据库后重试", ex);
        }
    }

    public void logout() {
        currentSession = null;
    }

    public UserSession currentSession() {
        return currentSession;
    }

    public boolean hasPermission(UserSession session, Permission permission) {
        return permissionService.has(session, permission);
    }

    public void requirePermission(UserSession session, Permission permission) {
        permissionService.require(session, permission);
    }

    private static String normalizeUsername(String username) {
        return username == null ? "" : username.trim();
    }

    private void validateUsername(String username) {
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new AuthException("用户名需为 4～20 位字母、数字或下划线");
        }
    }

    private void validatePassword(String password, String confirmPassword) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH || password.length() > MAX_PASSWORD_LENGTH) {
            throw new AuthException("口令长度需为 8～64 位");
        }
        if (!password.equals(confirmPassword)) {
            throw new AuthException("两次输入的口令不一致");
        }
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            }
        }
        if (!hasLetter || !hasDigit) {
            throw new AuthException("口令至少包含一个字母和一个数字");
        }
    }
}
