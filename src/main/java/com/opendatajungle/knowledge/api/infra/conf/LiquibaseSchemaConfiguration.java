package com.opendatajungle.knowledge.api.infra.conf;

import liquibase.integration.spring.SpringLiquibase;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

@Configuration
public class LiquibaseSchemaConfiguration implements BeanPostProcessor {
    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof SpringLiquibase liquibase) {
            createSchemaIfMissing(liquibase.getDataSource(), liquibase.getLiquibaseSchema());
        }
        return bean;
    }

    private void createSchemaIfMissing(DataSource dataSource, String schema) {
        if (dataSource == null || !StringUtils.hasText(schema)) {
            return;
        }

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA IF NOT EXISTS " + schema);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not create the Liquibase schema '" + schema + "'", e);
        }
    }
}
