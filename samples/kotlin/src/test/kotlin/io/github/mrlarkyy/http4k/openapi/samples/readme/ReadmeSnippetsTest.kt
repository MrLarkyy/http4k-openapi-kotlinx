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
    fun `changed, unmarked and indented blocks and an unknown region are reported`() {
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

            ~~~kotlin
            val c = 1
            ~~~

                val d = 1

            Text.

            ${'\t'}val e = 1

            - A list item.

                val f = 1

            > ```kotlin
            > val g = 1
            > ```
            >
            >     val h = 1

            - Another item.
            # Heading
                val i = 1
            """.trimIndent()

        val problems = ReadmeSnippets.problems(markdown) { source }

        assertEquals(
            listOf(
                "README line 3: differs from samples/A.kt#a, line 1 of the snippet",
                "README line 6: the block has no snippet marker",
                "README line 10: samples/A.kt#b needs exactly one start and one end line",
                "README line 14: the block has no snippet marker",
                "README line 18: indented code block, use a fenced block with a snippet marker",
                "README line 22: indented code block, use a fenced block with a snippet marker",
                "README line 26: indented code block, use a fenced block with a snippet marker",
                "README line 28: the block has no snippet marker",
                "README line 32: indented code block, use a fenced block with a snippet marker",
                "README line 36: indented code block, use a fenced block with a snippet marker",
            ),
            problems,
        )
    }
}
