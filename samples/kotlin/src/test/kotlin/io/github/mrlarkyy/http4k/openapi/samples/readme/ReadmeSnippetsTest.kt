package io.github.mrlarkyy.http4k.openapi.samples.readme

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadmeSnippetsTest {
    @Test
    fun `every README code block equals its source`() {
        // Tests run in the module directory, two levels below the repository root.
        val root = File("../..")

        val problems =
            ReadmeSnippets.problems(root.resolve("README.md").readText()) { path ->
                root.resolve(path).takeIf { it.isFile }?.readText()
            }

        assertEquals(emptyList(), problems)
    }

    @Test
    fun `a changed block, an unmarked block and an unknown region are reported`() {
        val source = "    // snippet:start a\n    val a = 1\n    // snippet:end a\n"
        val markdown =
            """
            <!-- snippet: samples/A.kt#a -->
            ```kotlin
            val a = 2
            ```

            ```kotlin
            val b = 1
            ```
            <!-- snippet: samples/A.kt#b -->
            ```kotlin
            val a = 1
            ```
            """.trimIndent()

        val problems = ReadmeSnippets.problems(markdown) { source }

        assertEquals(
            listOf(
                "README line 3: differs from samples/A.kt#a, line 1 of the snippet",
                "README line 6: the block has no snippet marker",
                "README line 10: samples/A.kt#b needs exactly one start and one end line",
            ),
            problems,
        )
    }
}
