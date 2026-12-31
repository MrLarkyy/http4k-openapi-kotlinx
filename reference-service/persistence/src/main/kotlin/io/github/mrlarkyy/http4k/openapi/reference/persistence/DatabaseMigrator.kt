package io.github.mrlarkyy.http4k.openapi.reference.persistence

import org.flywaydb.core.Flyway
import javax.sql.DataSource

/** Brings the schema of a Postgres database up to date. */
public class DatabaseMigrator(
    private val dataSource: DataSource,
) {
    /** Applies the pending migrations and returns how many there were. */
    public fun migrate(): Int =
        Flyway
            .configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .failOnMissingLocations(true)
            .load()
            .migrate()
            .migrationsExecuted
}
