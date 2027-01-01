package io.github.mrlarkyy.http4k.extras.linkage

import io.github.mrlarkyy.http4k.openapi.linkage.LinkageScan
import io.github.mrlarkyy.http4k.openapi.linkage.MainClasses
import io.github.mrlarkyy.http4k.openapi.linkage.VersionEntry
import kotlin.test.Test
import kotlin.test.assertEquals

class FiltersLinkageTest {
    @Test
    fun `main classes only reference http4k members the runtime has`() {
        val problems =
            LinkageScan.problems(
                MainClasses.read(),
                listOf("org/http4k/"),
                FiltersLinkageTest::class.java.classLoader,
                VersionEntry.current(),
            )

        assertEquals(emptyList(), problems)
    }
}
