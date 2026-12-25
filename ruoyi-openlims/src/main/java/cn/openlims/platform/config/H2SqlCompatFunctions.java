package cn.openlims.platform.config;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;

/**
 * H2 兼容函数：让若依官方 Mapper（MySQL 方言）在本地 H2 演示库中也能执行。
 *
 * <p>只在 H2 启动时由 {@link H2CompatibilityConfig} 注册为 DATE_FORMAT / FIND_IN_SET 别名；
 * MySQL 部署不会加载这些别名，仍使用数据库原生的同名函数。</p>
 */
public final class H2SqlCompatFunctions {

    private H2SqlCompatFunctions() {
    }

    private static final DateTimeFormatter PARSER = new DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd HH:mm:ss")
            .optionalStart()
            .appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true)
            .optionalEnd()
            .toFormatter();

    /**
     * 支持若依列表页使用的 {@code date_format(column, '%Y%m%d')} 及字符串日期参数。
     */
    public static String dateFormat(String value, String pattern) {
        if (value == null || pattern == null) {
            return null;
        }
        try {
            String normalized = value.trim().replace('T', ' ');
            if (normalized.length() > 10) {
                normalized = normalized.replaceFirst("([+-]\\d{2}(:?\\d{2})?|Z)$", "");
            }
            LocalDateTime dateTime;
            if (normalized.length() <= 10) {
                dateTime = LocalDate.parse(normalized).atStartOfDay();
            } else {
                dateTime = LocalDateTime.parse(normalized, PARSER);
            }
            String javaPattern = pattern
                    .replace("%Y", "yyyy")
                    .replace("%m", "MM")
                    .replace("%d", "dd")
                    .replace("%H", "HH")
                    .replace("%i", "mm")
                    .replace("%s", "ss");
            return dateTime.format(DateTimeFormatter.ofPattern(javaPattern));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /**
     * MySQL {@code FIND_IN_SET(needle, haystack)} 的 1 起始下标语义。
     */
    public static int findInSet(String needle, String haystack) {
        if (needle == null || haystack == null) {
            return 0;
        }
        String[] parts = haystack.split(",");
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].trim().equals(needle)) {
                return i + 1;
            }
        }
        return 0;
    }
}
