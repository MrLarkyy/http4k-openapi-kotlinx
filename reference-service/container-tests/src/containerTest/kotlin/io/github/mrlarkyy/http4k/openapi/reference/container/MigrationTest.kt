package io.github.mrlarkyy.http4k.openapi.reference.container

import io.github.mrlarkyy.http4k.openapi.reference.persistence.DatabaseMigrator
import kotlin.test.Test
import kotlin.test.assertEquals

class MigrationTest {
    private val migrator = DatabaseMigrator(PostgresTestDatabase.create())

    @Test
    fun `migrating an empty database applies every migration once`() {
        val first = migrator.migrate()
        val second = migrator.migrate()

        assertEquals(listOf(1, 0), listOf(first, second))
    }
}
