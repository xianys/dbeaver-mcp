package dev.felipeflohr.dbeavermcp.module.query.service;

import dev.felipeflohr.dbeavermcp.exception.DBeaverMCPValidationException;
import dev.felipeflohr.dbeavermcp.module.connection.manager.ConnectionManager;
import dev.felipeflohr.dbeavermcp.module.query.model.StatementResponseDTO;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.statement.select.Select;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

@NullMarked
@Service
class ExtendedQueryServiceImpl extends GenericQueryServiceImpl {
    private static final Pattern SIDE_EFFECTS = Pattern.compile(
            "/\\*(?:!|M!)|\\bINTO\\b|\\bLOCK\\s+IN\\s+SHARE\\s+MODE\\b"
                    + "|\\bFOR\\s+(?:UPDATE|NO\\s+KEY\\s+UPDATE|(?:KEY\\s+)?SHARE)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> INVALID_IDENTIFIER_STATES = Set.of("42P01", "42703", "42S02", "42S22");

    ExtendedQueryServiceImpl(ConnectionManager connectionManager, ObjectMapper objectMapper) {
        super(connectionManager, objectMapper);
    }

    @Override
    public List<StatementResponseDTO> executeReadOnlyStatements(
            List<String> statements, String connectionName, @Nullable Integer timeoutInSeconds)
            throws DBeaverMCPValidationException {
        ExecutorService parserExecutor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            for (String sql : statements) {
                validateSelect(sql, parserExecutor);
            }
        } finally {
            parserExecutor.shutdownNow();
        }
        return super.executeReadOnlyStatements(statements, connectionName, timeoutInSeconds);
    }

    private void validateSelect(String sql, ExecutorService parserExecutor) throws DBeaverMCPValidationException {
        if (SIDE_EFFECTS.matcher(sql).find()) {
            throw new DBeaverMCPValidationException("SELECT INTO, locking clauses and executable comments are not allowed.");
        }

        try {
            var parsed = CCJSqlParserUtil.parseStatements(sql, parserExecutor, null);
            if (parsed == null || parsed.size() != 1 || !(parsed.get(0) instanceof Select)) {
                throw new DBeaverMCPValidationException("Each SQL input must contain one read-only SELECT statement.");
            }
        } catch (JSQLParserException e) {
            throw new DBeaverMCPValidationException("SQL could not be validated as a read-only SELECT.");
        }
    }

    @Override
    protected boolean errorIsAboutInvalidIdentifier(SQLException exception) {
        String state = exception.getSQLState();
        return state != null && INVALID_IDENTIFIER_STATES.contains(state);
    }
}
