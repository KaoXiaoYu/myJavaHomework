package cn.openlims.platform.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Locale;

/**
 * 本地 H2 演示库的启动适配：若依官方 Mapper 使用 MySQL 的 DATE_FORMAT / FIND_IN_SET，
 * 在 H2 上启动时注册同名 Java 别名。MySQL 环境自动跳过，不改变生产 SQL。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class H2CompatibilityConfig implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(H2CompatibilityConfig.class);
    private static final String DATE_FORMAT_ALIAS =
            "CREATE ALIAS IF NOT EXISTS DATE_FORMAT FOR \"cn.openlims.platform.config.H2SqlCompatFunctions.dateFormat\"";
    private static final String FIND_IN_SET_ALIAS =
            "CREATE ALIAS IF NOT EXISTS FIND_IN_SET FOR \"cn.openlims.platform.config.H2SqlCompatFunctions.findInSet\"";

    private final DataSource dataSource;

    public H2CompatibilityConfig(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            String product = connection.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase(Locale.ROOT).contains("h2")) {
                return;
            }
            statement.execute(DATE_FORMAT_ALIAS);
            statement.execute(FIND_IN_SET_ALIAS);
            log.info("H2 compatibility aliases registered: DATE_FORMAT, FIND_IN_SET");
        }
    }
}
