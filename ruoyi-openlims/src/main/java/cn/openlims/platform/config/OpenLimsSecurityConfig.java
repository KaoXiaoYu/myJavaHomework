package cn.openlims.platform.config;

import cn.openlims.platform.identity.model.AccountEntity;
import cn.openlims.platform.identity.repository.AccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Configuration
public class OpenLimsSecurityConfig {

    private static final String RUOYI_EXCHANGE_PATH = "/api/v1/auth/ruoyi-exchange";

    @Bean
    @Order(1)
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationConverter converter,
            BearerTokenResolver bearerTokenResolver
    ) throws Exception {
        return http
                .securityMatcher("/api/v1/**", "/actuator/**")
                .csrf(csrf -> csrf.disable())
                .cors(cors -> {})
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/api/v1/public/**", "/api/v1/auth/login", "/api/v1/auth/register", RUOYI_EXCHANGE_PATH, "/api/v1/auth/refresh", "/api/v1/auth/logout", "/actuator/health", "/actuator/info").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/discussions", "/api/v1/discussions/**").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasAnyRole("TEACHER", "CORE_STUDENT")
                        .anyRequest().authenticated()
                )
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .bearerTokenResolver(bearerTokenResolver)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
                .build();
    }

    /**
     * 统一登录换取接口的 Authorization 头里携带的是若依 Token（不是 OpenLIMS JWT）。
     * 这个路径必须绕开 JWT 解码器，否则若依 Token 会在进入 controller 前被拒绝为 401；
     * 控制器再用 TokenService 校验若依 Token 并换取 OpenLIMS 自己的令牌。
     */
    @Bean
    BearerTokenResolver openLimsBearerTokenResolver() {
        DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
        return request -> RUOYI_EXCHANGE_PATH.equals(request.getServletPath()) ? null : delegate.resolve(request);
    }

    @Bean
    SecretKey jwtSecretKey(@Value("${openlims.security.jwt.secret}") String secret) {
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("OPENLIMS_JWT_SECRET 至少需要 32 字节");
        }
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key, @Value("${openlims.security.jwt.issuer}") String issuer) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer)));
        return decoder;
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter(AccountRepository accounts) {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            UUID accountId;
            try {
                accountId = UUID.fromString(jwt.getSubject());
            } catch (IllegalArgumentException exception) {
                throw new InvalidBearerTokenException("登录状态无效", exception);
            }
            AccountEntity account = accounts.findById(accountId)
                    .filter(AccountEntity::isEnabled)
                    .orElseThrow(() -> new InvalidBearerTokenException("账号不可用"));
            List<GrantedAuthority> authorities = new ArrayList<>();
            authorities.add(new SimpleGrantedAuthority("ROLE_" + account.getRole().name()));
            account.getRole().permissions()
                    .forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission.name())));
            return authorities;
        });
        return converter;
    }
}
