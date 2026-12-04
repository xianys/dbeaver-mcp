package dev.felipeflohr.dbeavermcp.module.connection.datasource;

import dev.felipeflohr.dbeavermcp.module.connection.enumeration.DatabaseType;
import org.jspecify.annotations.NullMarked;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.sqlite.SQLiteConfig;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

@NullMarked
public class DBeaverMCPDatasource extends SimpleDriverDataSource {
    private final DatabaseType databaseType;

    public DBeaverMCPDatasource(DatabaseType databaseType, Class<? extends Driver> driver, String url, String username, String password) {
        this.databaseType = databaseType;
        setDriverClass(driver);
        setUrl(url);
        setUsername(username);
        setPassword(password);

        if (databaseType == DatabaseType.SQLITE) {
            SQLiteConfig config = new SQLiteConfig();
            config.setReadOnly(true);
            config.enableLoadExtension(false);
            Properties properties = config.toProperties();
            properties.setProperty("limit_attached", "0");
            setConnectionProperties(properties);
        }
    }

    @Override
    protected Connection getConnectionFromDriver(Properties properties) throws SQLException {
        Connection connection = super.getConnectionFromDriver(properties);
        try {
            configureReadOnlyTransaction(connection);
            return connection;
        } catch (SQLException | RuntimeException e) {
            try {
                connection.close();
            } catch (SQLException closeError) {
                e.addSuppressed(closeError);
            }
            throw e;
        }
    }

    private void configureReadOnlyTransaction(Connection connection) throws SQLException {
        switch (databaseType) {
            case MYSQL -> {
                // Set a server-side default even when the JDBC URL disables read-only propagation.
                executeSetup(connection, "SET SESSION TRANSACTION READ ONLY");
                connection.setAutoCommit(false);
            }
            case DAMENG, GAUSSDB -> {
                connection.setAutoCommit(false);
                executeSetup(connection, "SET TRANSACTION READ ONLY");
            }
            case SQLITE -> {
                if (!connection.isReadOnly()) throw new SQLException("SQLite file was not opened read-only");
                executeSetup(connection, "PRAGMA query_only = ON");
                connection.setAutoCommit(false);
            }
            case POSTGRES, ORACLE, FIREBIRD -> {
                connection.setAutoCommit(false);
                connection.setReadOnly(true);
            }
        }
    }

    private void executeSetup(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout(10);
            statement.execute(sql);
        }
    }
}
