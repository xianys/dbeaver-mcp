package dev.felipeflohr.dbeavermcp.module.query.service;

import dev.felipeflohr.dbeavermcp.exception.DBeaverMCPValidationException;
import dev.felipeflohr.dbeavermcp.module.connection.datasource.DBeaverMCPDatasource;
import dev.felipeflohr.dbeavermcp.module.connection.enumeration.DatabaseType;
import dev.felipeflohr.dbeavermcp.module.connection.manager.ConnectionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.sqlite.JDBC;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ExtendedQueryServiceTest {
    private final ConnectionManager connectionManager = mock(ConnectionManager.class);
    private final ExtendedQueryServiceImpl queryService = new ExtendedQueryServiceImpl(connectionManager, new ObjectMapper());

    @TempDir
    Path directory;

    @Test
    void queriesExistingSqliteFileInReadOnlyMode() throws Exception {
        String url = "jdbc:sqlite:" + directory.resolve("test.db");
        try (var connection = DriverManager.getConnection(url);
             var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE example (id INTEGER)");
            statement.execute("INSERT INTO example VALUES (1)");
        }

        var dataSource = new DBeaverMCPDatasource(DatabaseType.SQLITE, JDBC.class, url, "", "");
        when(connectionManager.getDataSourceFromConnectionName("temporary")).thenReturn(dataSource);
        var result = queryService.executeReadOnlyStatements(
                List.of("WITH filtered AS (SELECT id FROM example) SELECT id FROM filtered;"), "temporary", 5);
        assertEquals(1, result.getFirst().getResponse().getFirst().get("id"));

        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            assertTrue(connection.isReadOnly());
            assertThrows(SQLException.class, () -> statement.executeUpdate("DELETE FROM example"));
        }
    }

    @Test
    void missingSqliteFileIsNotCreated() {
        Path database = directory.resolve("missing.db");
        var dataSource = new DBeaverMCPDatasource(DatabaseType.SQLITE, JDBC.class, "jdbc:sqlite:" + database, "", "");
        assertThrows(SQLException.class, dataSource::getConnection);
        assertFalse(database.toFile().exists());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "DELETE FROM example",
            "WITH filtered AS (SELECT 1) DELETE FROM example",
            "SELECT 1; SELECT 2",
            "SELECT id INTO copy FROM example",
            "SELECT id FROM example FOR UPDATE"
    })
    void rejectsNonReadOnlyInputsBeforeOpeningConnection(String sql) {
        assertThrows(DBeaverMCPValidationException.class,
                () -> queryService.executeReadOnlyStatements(List.of("SELECT 1", sql), "temporary", 5));
        verifyNoInteractions(connectionManager);
    }
}
