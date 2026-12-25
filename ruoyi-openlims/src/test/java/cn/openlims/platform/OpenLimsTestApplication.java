package cn.openlims.platform;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 旧 OpenLIMS 业务层测试专用启动类。
 *
 * <p>测试只加载 {@code cn.openlims.platform} 下的原有业务组件，不引入 RuoYi 的系统模块
 * （Redis、Quartz、MyBatis 等），从而保证 150 余项既有接口/事务测试保持原语义。</p>
 */
@SpringBootApplication
@EnableScheduling
@EnableMethodSecurity
public class OpenLimsTestApplication {

    /** 与 RuoYi {@code SecurityConfig#passwordEncoder()} 保持同一强度，供原业务认证服务使用。 */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
