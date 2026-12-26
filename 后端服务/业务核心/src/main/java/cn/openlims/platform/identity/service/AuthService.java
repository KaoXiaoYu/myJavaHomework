package cn.openlims.platform.identity.service;

import cn.openlims.platform.common.error.ApiException;
import cn.openlims.platform.identity.api.AuthModels;
import cn.openlims.platform.identity.model.AccountEntity;
import cn.openlims.platform.identity.model.RefreshTokenEntity;
import cn.openlims.platform.identity.model.Role;
import cn.openlims.platform.identity.repository.AccountRepository;
import cn.openlims.platform.identity.repository.MemberProfileRepository;
import cn.openlims.platform.identity.repository.RefreshTokenRepository;
import cn.openlims.platform.recruitment.repository.RecruitmentApplicationRepository;
import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.domain.model.LoginUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class AuthService {

    private static final String DEFAULT_RESET_PASSWORD = "OpenLIMS521";

    private final AccountRepository accounts;
    private final MemberProfileRepository profiles;
    private final RecruitmentApplicationRepository applications;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService tokens;
    private final RefreshTokenRepository refreshTokens;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Duration sessionRefreshTtl;
    private final Duration rememberedRefreshTtl;

    public AuthService(
            AccountRepository accounts,
            MemberProfileRepository profiles,
            RecruitmentApplicationRepository applications,
            PasswordEncoder passwordEncoder,
            JwtTokenService tokens,
            RefreshTokenRepository refreshTokens,
            @Value("${openlims.security.refresh-token.session-ttl}") Duration sessionRefreshTtl,
            @Value("${openlims.security.refresh-token.remembered-ttl}") Duration rememberedRefreshTtl
    ) {
        this.accounts = accounts;
        this.profiles = profiles;
        this.applications = applications;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
        this.sessionRefreshTtl = sessionRefreshTtl;
        this.rememberedRefreshTtl = rememberedRefreshTtl;
    }

    @Transactional
    public AuthSession login(AuthModels.LoginRequest request) {
        String normalizedUsername = normalizeUsername(request.username());
        AccountEntity account = accounts.findByUsernameIgnoreCase(normalizedUsername)
                .filter(AccountEntity::isEnabled)
                .filter(candidate -> passwordEncoder.matches(request.password(), candidate.getPasswordHash()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "账号或密码错误"));
        return createSession(account, Boolean.TRUE.equals(request.rememberMe()));
    }

    /**
     * 使用若依后台签发的登录态换取 OpenLIMS 自己的访问令牌与刷新令牌。
     * 若依 sys_role.role_key 与 OpenLIMS Role 的对应关系集中在这里维护，
     * 未映射的角色一律拒绝，不自动授予教师/管理员权限。
     */
    @Transactional
    public AuthSession exchangeFromRuoYi(LoginUser loginUser, boolean rememberLogin) {
        if (loginUser == null || loginUser.getUser() == null || loginUser.getUser().getUserId() == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "若依登录状态无效或已过期，请重新登录");
        }
        SysUser ruoyiUser = loginUser.getUser();
        if (!Objects.equals("0", ruoyiUser.getStatus()) || Objects.equals("2", ruoyiUser.getDelFlag())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "若依账号已停用，请联系管理员");
        }
        List<String> roleKeys = ruoyiUser.getRoles() == null ? List.of() : ruoyiUser.getRoles().stream()
                .filter(Objects::nonNull)
                .map(SysRole::getRoleKey)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(key -> !key.isEmpty())
                .distinct()
                .toList();
        Role openLimsRole = mapRuoYiRole(ruoyiUser.isAdmin(), roleKeys);
        String username = ruoyiUser.isAdmin() || "admin".equalsIgnoreCase(ruoyiUser.getUserName().trim())
                ? "teacher"
                : normalizeUsername(ruoyiUser.getUserName());
        AccountEntity account = accounts.findByUsernameIgnoreCase(username).orElse(null);
        if (account == null) {
            String randomPassword = UUID.randomUUID().toString();
            account = accounts.save(new AccountEntity(username, passwordEncoder.encode(randomPassword), openLimsRole));
        }
        if (account.getRole() != openLimsRole) {
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "若依账号「" + username + "」的角色与 OpenLIMS 本地账号不一致，请管理员核对 sys_role 配置"
            );
        }
        if (!account.isEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OpenLIMS 账号已停用，请联系管理员");
        }
        return createSession(account, rememberLogin);
    }

    private Role mapRuoYiRole(boolean superAdmin, List<String> roleKeys) {
        if (superAdmin || roleKeys.contains("admin") || roleKeys.contains("teacher")) {
            return Role.TEACHER;
        }
        if (roleKeys.contains("core")) {
            return Role.CORE_STUDENT;
        }
        if (roleKeys.contains("member")) {
            return Role.MEMBER;
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "该若依账号尚未分配 OpenLIMS 可用的角色（teacher / core / member / admin）");
    }

    @Transactional
    public AuthSession register(AuthModels.RegisterRequest request) {
        String normalizedUsername = normalizeUsername(request.username());
        if (accounts.existsByUsernameIgnoreCase(normalizedUsername)) {
            throw new ApiException(HttpStatus.CONFLICT, "该账号已被注册");
        }
        AccountEntity account = accounts.save(new AccountEntity(
                normalizedUsername,
                passwordEncoder.encode(request.password()),
                Role.VISITOR
        ));
        return createSession(account, false);
    }

    public static String normalizeUsername(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.contains("@")) return trimmed.toLowerCase();
        if (trimmed.matches("\\+?[0-9][0-9 -]*")) return trimmed.replaceAll("[ -]", "");
        return trimmed;
    }

    @Transactional
    public AuthSession refresh(String rawRefreshToken) {
        Instant now = Instant.now();
        RefreshTokenEntity current = refreshTokens.findLockedByTokenHash(hash(rawRefreshToken))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录"));
        if (!current.isActiveAt(now)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }
        current.revoke(now);
        refreshTokens.saveAndFlush(current);
        return createSession(current.getAccount(), current.isRememberLogin());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) return;
        refreshTokens.findByTokenHash(hash(rawRefreshToken)).ifPresent(token -> token.revoke(Instant.now()));
    }

    @Transactional
    public void changePassword(Authentication authentication, AuthModels.ChangePasswordRequest request) {
        AccountEntity account = requireAccount(authentication);
        if (!passwordEncoder.matches(request.currentPassword(), account.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "当前密码不正确");
        }
        if (passwordEncoder.matches(request.newPassword(), account.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "新密码不能与当前密码相同");
        }
        resetPassword(account, request.newPassword());
    }

    @Transactional
    public void resetPassword(AccountEntity account, String newPassword) {
        account.changePasswordHash(passwordEncoder.encode(newPassword));
        accounts.save(account);
        refreshTokens.deleteByAccount_Id(account.getId());
    }

    @Transactional
    public void resetPasswordToDefault(AccountEntity account) {
        resetPassword(account, DEFAULT_RESET_PASSWORD);
    }

    @Transactional(readOnly = true)
    public AuthModels.AccountView current(Authentication authentication) {
        return toView(requireAccount(authentication));
    }

    @Transactional(readOnly = true)
    public AccountEntity requireAccount(Authentication authentication) {
        try {
            UUID accountId = UUID.fromString(authentication.getName());
            return accounts.findById(accountId)
                    .filter(AccountEntity::isEnabled)
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "账号不可用"));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "登录状态无效");
        }
    }

    private AuthSession createSession(AccountEntity account, boolean rememberLogin) {
        JwtTokenService.IssuedToken token = tokens.issue(account);
        String rawRefreshToken = newRefreshToken();
        Duration refreshTtl = rememberLogin ? rememberedRefreshTtl : sessionRefreshTtl;
        Instant refreshExpiresAt = Instant.now().plus(refreshTtl);
        refreshTokens.deleteByExpiresAtBefore(Instant.now().minus(Duration.ofDays(1)));
        refreshTokens.save(new RefreshTokenEntity(account, hash(rawRefreshToken), rememberLogin, refreshExpiresAt));
        AuthModels.AuthResponse response = new AuthModels.AuthResponse(
                token.value(), "Bearer", token.expiresAt(), toView(account)
        );
        return new AuthSession(response, rawRefreshToken, refreshTtl, rememberLogin);
    }

    private String newRefreshToken() {
        byte[] bytes = new byte[48];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }

    private AuthModels.AccountView toView(AccountEntity account) {
        var profile = profiles.findByAccountId(account.getId());
        return new AuthModels.AccountView(
                account.getId(),
                account.getUsername(),
                account.getRole(),
                account.getRole().permissions().stream().map(Enum::name).sorted().toList(),
                account.getRole().isSystemAdmin(),
                profile.isPresent(),
                applications.findByApplicantId(account.getId()).isPresent(),
                profile.map(memberProfile -> memberProfile.getName()).orElse(account.getUsername()),
                profile.map(memberProfile -> memberProfile.getAvatarUrl()).orElse(null)
        );
    }

    public record AuthSession(
            AuthModels.AuthResponse response,
            String refreshToken,
            Duration refreshTtl,
            boolean rememberLogin
    ) {
    }
}
