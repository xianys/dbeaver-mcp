package dev.felipeflohr.dbeavermcp.module.connection.datasource;

import dev.felipeflohr.dbeavermcp.exception.DBeaverMCPValidationException;
import dev.felipeflohr.dbeavermcp.module.connection.enumeration.DatabaseType;
import jakarta.annotation.PreDestroy;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Driver;

@Component
public class GaussDbJdbcDriver {
    @Value("${dbeavermcp.gaussdb.driver-jar:}")
    private String driverJar;

    private @Nullable URLClassLoader loader;
    private @Nullable Class<? extends Driver> driverClass;

    public synchronized Class<? extends Driver> getDriverClass() throws DBeaverMCPValidationException {
        if (driverClass != null) return driverClass;
        if (driverJar.isBlank() || !Files.isRegularFile(Path.of(driverJar))) {
            throw new DBeaverMCPValidationException(
                    "Set dbeavermcp.gaussdb.driver-jar to the Huawei gsjdbc4 JAR used by DBeaver.");
        }

        try {
            URL jar = Path.of(driverJar).toUri().toURL();
            // Huawei's driver uses the same class name as upstream PostgreSQL. The platform
            // parent shares JDBC interfaces while keeping the drivers in separate class loaders.
            URLClassLoader candidate = new URLClassLoader(new URL[]{jar}, ClassLoader.getPlatformClassLoader());
            try {
                driverClass = Class.forName(DatabaseType.GAUSSDB.getDriverClassName(), true, candidate).asSubclass(Driver.class);
                loader = candidate;
                return driverClass;
            } catch (ClassNotFoundException | ClassCastException | LinkageError e) {
                try {
                    candidate.close();
                } catch (IOException closeError) {
                    e.addSuppressed(closeError);
                }
                throw e;
            }
        } catch (ClassNotFoundException | ClassCastException | LinkageError | IOException e) {
            throw new DBeaverMCPValidationException("Unable to load the Huawei GaussDB JDBC driver.", e);
        }
    }

    @PreDestroy
    synchronized void close() throws IOException {
        if (loader != null) loader.close();
    }
}
