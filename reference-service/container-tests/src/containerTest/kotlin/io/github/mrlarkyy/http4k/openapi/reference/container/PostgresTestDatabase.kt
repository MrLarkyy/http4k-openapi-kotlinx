package io.github.mrlarkyy.http4k.openapi.reference.container

import org.postgresql.ds.PGSimpleDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import java.util.concurrent.atomic.AtomicInteger

/** One Postgres container per test JVM, with a database of its own for every test. Testcontainers removes it. */
internal object PostgresTestDatabase {
    private val container by lazy { PostgreSQLContainer("postgres:18.7-alpine").apply { start() } }
    private val databases = AtomicInteger()

    /** An empty database. */
    fun create(): PGSimpleDataSource {
        val name = "test_${databases.incrementAndGet()}"
        dataSource(container.databaseName).connection.use { connection ->
            connection.createStatement().use { it.execute("create database $name") }
        }
        return dataSource(name)
    }

    /** A second way into [database] whose statements give up on a lock after a moment. */
    fun impatient(database: PGSimpleDataSource): PGSimpleDataSource =
        dataSource(checkNotNull(database.databaseName) { "The data source names no database" })
            .apply { options = "-c lock_timeout=500ms" }

    private fun dataSource(database: String): PGSimpleDataSource =
        PGSimpleDataSource().apply {
            setURL(container.jdbcUrl)
            databaseName = database
            user = container.username
            password = container.password
        }
}
