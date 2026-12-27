package com.aianik.anik.ai.starter;

import org.springframework.boot.jdbc.init.DataSourceScriptDatabaseInitializer;
import org.springframework.boot.sql.init.DatabaseInitializationSettings;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Creates the tables in an empty database (H2 or MySQL) and adds what older databases lack.
 * Existing data is never touched.
 */
@Component
public class DatabaseSetup extends DataSourceScriptDatabaseInitializer {

    private final DataSource dataSource;

    public DatabaseSetup(DataSource dataSource) {
        super(dataSource, new DatabaseInitializationSettings());
        this.dataSource = dataSource;
    }

    @Override
    public boolean initializeDatabase() {
        String product;
        boolean empty;
        int passwordLength;
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData meta = connection.getMetaData();
            product = meta.getDatabaseProductName();
            try (ResultSet tables = meta.getTables(connection.getCatalog(), null, "anik_ai_user", null)) {
                empty = !tables.next();
            }
            try (ResultSet column = meta.getColumns(connection.getCatalog(), null, "anik_ai_user", "password")) {
                passwordLength = column.next() ? column.getInt("COLUMN_SIZE") : 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("The database cannot be reached", e);
        }
        if (!product.equals("H2") && !product.equals("MySQL") && !product.equals("MariaDB")) {
            return false;
        }
        if (empty) {
            run("anik_ai_schema.sql");
        } else {
            if (passwordLength < 255) {
                new JdbcTemplate(dataSource).execute("ALTER TABLE anik_ai_user MODIFY password VARCHAR(255) NOT NULL");
            }
            run("anik_ai_upgrade.sql");
        }
        return true;
    }

    private void run(String script) {
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(new ClassPathResource(script));
        populator.setSqlScriptEncoding("UTF-8");
        populator.execute(dataSource);
    }
}
