package vn.acq.simulator.config;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Kiểm tra đích trước khi Flyway mở kết nối hoặc thay đổi schema. */
@Configuration(proxyBeanMethods = false)
public class DatabaseSafetyGuard {
    public static void validate(String url, String expectedName) {
        try {
            if (expectedName == null || !expectedName.matches("[a-z][a-z0-9_]*_v2")
                    || url == null || !url.startsWith("jdbc:postgresql://")) {
                throw new IllegalArgumentException();
            }
            URI uri = URI.create(url.substring(5));
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null
                    || uri.getFragment() != null || !uri.getRawPath().equals("/" + expectedName)) {
                throw new IllegalArgumentException();
            }
        } catch (RuntimeException exception) {
            // Không đưa URL hoặc thông tin xác thực vào thông báo lỗi.
            throw new IllegalStateException("V2 requires an explicit PostgreSQL database name ending in _v2 and a matching JDBC URL without parameters.");
        }
    }

    @Bean
    public FlywayMigrationStrategy isolatedDatabaseMigration(
            @Value("${spring.datasource.url}") String url,
            @Value("${acq.database-name}") String databaseName,
            @Value("${spring.flyway.url:}") String separateFlywayUrl) {
        validate(url, databaseName);
        if(!separateFlywayUrl.isBlank()) throw new IllegalStateException("V2 Flyway must use the application datasource");
        return flyway -> {
            flyway.migrate();
        };
    }
}
