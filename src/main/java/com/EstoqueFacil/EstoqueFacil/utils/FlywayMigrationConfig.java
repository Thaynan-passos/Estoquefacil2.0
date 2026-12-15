package com.EstoqueFacil.EstoqueFacil.utils;

import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Garante a execução das migrações Flyway imediatamente após a criação do DataSource,
 * antes da validação de schema do Hibernate (compatível com Spring Boot 4 sem starter dedicado).
 */
@Configuration
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "true", matchIfMissing = true)
public class FlywayMigrationConfig {

    private static final Logger log = LoggerFactory.getLogger(FlywayMigrationConfig.class);

    @Bean
    public static BeanPostProcessor flywayDataSourceMigrationProcessor(Environment env) {
        AtomicBoolean migrated = new AtomicBoolean(false);
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof DataSource dataSource && migrated.compareAndSet(false, true)) {
                    String locations = env.getProperty("spring.flyway.locations", "classpath:db/migration");
                    boolean baselineOnMigrate = env.getProperty("spring.flyway.baseline-on-migrate", Boolean.class, true);
                    String baselineVersion = env.getProperty("spring.flyway.baseline-version", "0");

                    log.info("Executando migrações Flyway a partir de {}...", locations);
                    Flyway.configure()
                            .dataSource(dataSource)
                            .locations(locations.split(","))
                            .baselineOnMigrate(baselineOnMigrate)
                            .baselineVersion(baselineVersion)
                            .load()
                            .migrate();
                }
                return bean;
            }
        };
    }
}
