package dev.felipeflohr.dbeavermcp.module.connection.manager;

import dev.felipeflohr.dbeavermcp.exception.DBeaverMCPValidationException;
import dev.felipeflohr.dbeavermcp.module.connection.datasource.DBeaverMCPDatasource;
import dev.felipeflohr.dbeavermcp.module.connection.datasource.GaussDbJdbcDriver;
import dev.felipeflohr.dbeavermcp.module.connection.enumeration.DatabaseType;
import dev.felipeflohr.dbeaverconfig.data.auth.DBeaverAuthConnectionData;
import dev.felipeflohr.dbeaverconfig.data.auth.DBeaverAuthSSHTunnel;
import dev.felipeflohr.dbeaverconfig.data.datasource.DBeaverConnection;
import dev.felipeflohr.dbeaverconfig.data.datasource.DBeaverConnectionConfigurationHandlers;
import dev.felipeflohr.dbeaverconfig.data.datasource.DBeaverConnectionConfigurationSSHTunnelProperties;
import dev.felipeflohr.dbeaverconfig.data.datasource.DBeaverDataSources;
import dev.felipeflohr.dbeavermcp.module.dbeaver.service.DBeaverCipherService;
import dev.felipeflohr.dbeavermcp.module.dbeaver.service.DBeaverDataSourceService;
import dev.felipeflohr.dbeavermcp.module.ssh.manager.SSHTunnelManager;
import dev.felipeflohr.dbeavermcp.util.JdbcUrlUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NullMarked;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Driver;
import java.util.Map;
import java.util.Optional;

@Slf4j
@NullMarked
@RequiredArgsConstructor
@Service
class ConnectionManagerImpl implements ConnectionManager {
    private final DBeaverDataSourceService dBeaverDataSourceService;
    private final DBeaverCipherService dBeaverCipherService;
    private final SSHTunnelManager sshTunnelManager;

    private final GaussDbJdbcDriver gaussDbJdbcDriver;

    @Override
    public DataSource getDataSourceFromConnectionName(String connectionName) throws DBeaverMCPValidationException {
        var entry = getConnection(connectionName);
        DBeaverConnection connection = entry.getValue();
        DatabaseType databaseType = getDatabaseType(connection);
        String jdbcUrl = connection.getConfiguration().getUrl();

        if (databaseType == DatabaseType.SQLITE) {
            return createDataSource(databaseType, jdbcUrl, "", "");
        }

        DBeaverAuthConnectionData authData = dBeaverCipherService.getConnectionsAuthentication().get(entry.getKey());
        if (authData == null || authData.getConnection() == null) {
            throw new DBeaverMCPValidationException("Authentication data not found for connection %s.".formatted(connectionName));
        }
        String username = authData.getConnection().getUser();
        String password = Optional.ofNullable(authData.getConnection().getPassword()).orElse("");
        jdbcUrl = applySSHTunnelIfNeeded(entry.getKey(), connection, authData, jdbcUrl);
        return createDataSource(databaseType, jdbcUrl, username, password);
    }

    @Override
    public DatabaseType getDatabaseTypeFromConnectionName(String connectionName) throws DBeaverMCPValidationException {
        return getDatabaseType(getConnection(connectionName).getValue());
    }

    private DatabaseType getDatabaseType(DBeaverConnection connection) throws DBeaverMCPValidationException {
        String provider = connection.getProvider();
        return DatabaseType.fromProvider(provider).orElseThrow(
                () -> new DBeaverMCPValidationException("Database type not found for provider %s.".formatted(provider)));
    }

    private Map.Entry<String, DBeaverConnection> getConnection(String connectionName) throws DBeaverMCPValidationException {
        DBeaverDataSources dataSources = dBeaverDataSourceService.getDataSources();
        return dataSources.getConnections().entrySet().stream()
                .filter(entry -> entry.getValue().getName().equals(connectionName))
                .findFirst()
                .orElseThrow(() -> new DBeaverMCPValidationException("Connection name not found for %s.".formatted(connectionName)));
    }

    private DataSource createDataSource(DatabaseType type, String url, String username, String password)
            throws DBeaverMCPValidationException {
        try {
            Class<? extends Driver> driver = type == DatabaseType.GAUSSDB
                    ? gaussDbJdbcDriver.getDriverClass()
                    : Class.forName(type.getDriverClassName()).asSubclass(Driver.class);
            return new DBeaverMCPDatasource(type, driver, url, username, password);
        } catch (ClassNotFoundException e) {
            throw new DBeaverMCPValidationException("JDBC driver unavailable for %s.".formatted(type.getProvider()), e);
        }
    }

    private String applySSHTunnelIfNeeded(
            String connectionId,
            DBeaverConnection connectionData,
            DBeaverAuthConnectionData authData,
            String jdbcUrl
    ) throws DBeaverMCPValidationException {
        DBeaverConnectionConfigurationHandlers handlers = connectionData.getConfiguration().getHandlers();
        if (handlers == null || handlers.getSshTunnel() == null || !handlers.getSshTunnel().isEnabled()) {
            return jdbcUrl;
        }
        if (authData.getSshTunnel() == null) {
            throw new DBeaverMCPValidationException("SSH tunnel is enabled but no SSH credentials were found for connection %s".formatted(connectionData.getName()));
        }

        DBeaverConnectionConfigurationSSHTunnelProperties sshProps = handlers.getSshTunnel().getProperties();
        DBeaverAuthSSHTunnel sshAuth = authData.getSshTunnel();
        JdbcUrlUtils.JdbcUrlParts jdbcUrlParts = JdbcUrlUtils.extractJdbcUrlParts(jdbcUrl);
        int localPort = sshTunnelManager.openTunnel(
                connectionId,
                sshProps.getHost(),
                sshProps.getPort(),
                sshAuth.getUser(),
                sshAuth.getPassword(),
                jdbcUrlParts.host(),
                jdbcUrlParts.port()
        );

        String newJdbcUrl = JdbcUrlUtils.rewriteJdbcUrlHostAndPort(jdbcUrl, "localhost", localPort);
        log.info("Applied SSH tunnel to connection \"{}\".", connectionId);
        return newJdbcUrl;
    }
}
