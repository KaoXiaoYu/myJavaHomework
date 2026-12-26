package cn.openlims.platform.identity.controller;

import cn.openlims.platform.common.api.ApiResponse;
import cn.openlims.platform.common.error.ApiException;
import cn.openlims.platform.identity.api.AuthModels;
import cn.openlims.platform.identity.service.AuthService;
import com.ruoyi.framework.web.service.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    static final String REFRESH_COOKIE = "openlims_refresh_token";

    private final AuthService service;
    private final ObjectProvider<TokenService> tokenServiceProvider;
    private final boolean secureCookie;

    public AuthController(
            AuthService service,
            ObjectProvider<TokenService> tokenServiceProvider,
            @Value("${openlims.security.refresh-token.secure-cookie}") boolean secureCookie
    ) {
        this.service = service;
        this.tokenServiceProvider = tokenServiceProvider;
        this.secureCookie = secureCookie;
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthModels.AuthResponse>> login(
            @Valid @RequestBody AuthModels.LoginRequest request
    ) {
        return sessionResponse(service.login(request));
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthModels.AuthResponse>> register(
            @Valid @RequestBody AuthModels.RegisterRequest request
    ) {
        return sessionResponse(service.register(request));
    }

    /**
     * 若依后台登录成功后调用：用若依 Token 换取 OpenLIMS 令牌，实现统一登录。
     * 请求头 Authorization: Bearer &lt;若依 token&gt;
     */
    @PostMapping("/ruoyi-exchange")
    public ResponseEntity<ApiResponse<AuthModels.AuthResponse>> exchangeRuoYiToken(HttpServletRequest request) {
        // 单元测试切片只加载 OpenLIMS 模块，不启动若依框架；此时按服务不可用处理，不影响其它认证接口。
        TokenService tokenService = tokenServiceProvider.getIfAvailable();
        if (tokenService == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "若依登录服务未启用，无法换取 OpenLIMS 令牌");
        }
        return sessionResponse(service.exchangeFromRuoYi(tokenService.getLoginUser(request), false));
    }

    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<AuthModels.AuthResponse>> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken,
            HttpServletResponse response
    ) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "没有可恢复的登录状态");
        }
        try {
            return sessionResponse(service.refresh(refreshToken));
        } catch (ApiException exception) {
            response.addHeader(HttpHeaders.SET_COOKIE, clearCookie().toString());
            throw exception;
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken
    ) {
        service.logout(refreshToken);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, clearCookie().toString())
                .body(ApiResponse.ok(null));
    }

    @PutMapping("/password")
    public ApiResponse<Void> changePassword(
            Authentication authentication,
            @Valid @RequestBody AuthModels.ChangePasswordRequest request
    ) {
        service.changePassword(authentication, request);
        return ApiResponse.ok(null);
    }

    @GetMapping("/me")
    public ApiResponse<AuthModels.AccountView> me(Authentication authentication) {
        return ApiResponse.ok(service.current(authentication));
    }

    private ResponseEntity<ApiResponse<AuthModels.AuthResponse>> sessionResponse(
            AuthService.AuthSession session
    ) {
        ResponseCookie.ResponseCookieBuilder cookie = ResponseCookie.from(REFRESH_COOKIE, session.refreshToken())
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite("Lax")
                .path("/api/v1/auth")
                .maxAge(session.rememberLogin()
                        ? session.refreshTtl()
                        : Duration.ofSeconds(-1));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.build().toString())
                .body(ApiResponse.ok(session.response()));
    }

    private ResponseCookie clearCookie() {
        return ResponseCookie.from(REFRESH_COOKIE, "")
                .httpOnly(true)
                .secure(secureCookie)
                .sameSite("Lax")
                .path("/api/v1/auth")
                .maxAge(Duration.ZERO)
                .build();
    }
}
