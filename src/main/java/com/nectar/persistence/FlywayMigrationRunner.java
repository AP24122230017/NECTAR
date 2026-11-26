package com.nectar.persistence;

import com.nectar.config.DatabaseConfig;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;

public final class FlywayMigrationRunner {

    private FlywayMigrationRunner() {
    }

    public static void main(String[] args) {

        boolean testDatabase = args.length == 1 && "--test".equals(args[0]);
        if (args.length > 0 && !testDatabase) {
            throw new IllegalArgumentException("Supported argument: --test");
        }

        DatabaseConfig config = testDatabase
                ? DatabaseConfig.forTest()
                : new DatabaseConfig();

        Flyway flyway = Flyway.configure()
                .dataSource(
                        config.getJdbcUrl(),
                        config.getUsername(),
                        config.getPassword()
                )
                .locations("classpath:db/migration")
                .validateMigrationNaming(true)
                .load();

        MigrateResult result = flyway.migrate();

        System.out.println("\n==================================");
        System.out.println("NECTAR DATABASE MIGRATION SUCCESS");
        System.out.println("==================================");

        System.out.println("Migrations executed: " + result.migrationsExecuted);

        var current = flyway.info().current();

        System.out.println(
                "Schema version: " +
                (current != null ? current.getVersion() : "No version")
        );
    }
}