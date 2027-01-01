package io.github.mrlarkyy.http4k.openapi.http4k.linkage

import io.github.mrlarkyy.http4k.openapi.linkage.ClassFixtures
import io.github.mrlarkyy.http4k.openapi.linkage.ClassFixtures.method
import io.github.mrlarkyy.http4k.openapi.linkage.LinkageCheck
import io.github.mrlarkyy.http4k.openapi.linkage.LinkageScan
import io.github.mrlarkyy.http4k.openapi.linkage.MainClasses
import io.github.mrlarkyy.http4k.openapi.linkage.MemberReference
import io.github.mrlarkyy.http4k.openapi.linkage.VersionEntry
import kotlinx.serialization.KSerializer
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class Http4kLinkageTest {
    private val prefixes = listOf("org/http4k/", "kotlinx/serialization/")
    private val classLoader = Http4kLinkageTest::class.java.classLoader
    private val entry = VersionEntry.current()
    private val runtimeHttp4k: List<Int> = entry.http4k.split('.').map { it.toInt() }

    @Test
    fun `main classes only reference http4k and serialization members the runtime has`() {
        val problems = LinkageScan.problems(MainClasses.read(), prefixes, classLoader, entry)

        assertEquals(emptyList(), problems)
    }

    @Test
    fun `a reference to an absent serialization member is reported`() {
        val owner = "kotlinx/serialization/builtins/BuiltinSerializersKt"
        val subject =
            ClassFixtures.define("t/Subject") {
                method("call") { visitMethodInsn(Opcodes.INVOKESTATIC, owner, "nope", "()V", false) }
            }
        val loader = ClassFixtures.loader(mapOf("t/Subject" to subject))

        val problems = LinkageScan.problems(listOf(subject), prefixes, loader, entry)

        assertEquals(listOf("$entry: t/Subject -> method $owner.nope()V is missing"), problems)
    }

    @Test
    fun `the entry runs the serialization version it claims`() {
        assertEquals(entry.serialization, KSerializer::class.java.`package`.implementationVersion)
    }

    @Test
    fun `fixture compiled against the lowest http4k shows the ApiInfo constructor break`() {
        val bytes =
            assertNotNull(
                classLoader.getResourceAsStream("io/github/mrlarkyy/http4k/openapi/http4k/linkage/LegacyApiInfoCaller.class"),
                "fixture class file not found",
            ).use { it.readBytes() }

        val references = LinkageCheck.references(bytes, prefixes)
        assertContains(
            references,
            MemberReference(
                "org/http4k/contract/openapi/ApiInfo",
                "<init>",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ILkotlin/jvm/internal/DefaultConstructorMarker;)V",
                MemberReference.Kind.CONSTRUCTOR,
            ),
        )
        val missing = LinkageCheck.missing(references, classLoader)

        val changesAt = listOf(6, 54, 0, 0)
        val expected =
            if (compare(runtimeHttp4k, changesAt) < 0) {
                emptyList()
            } else {
                listOf(
                    "constructor org/http4k/contract/openapi/ApiInfo.<init>" +
                        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ILkotlin/jvm/internal/DefaultConstructorMarker;)V",
                )
            }
        assertEquals(expected, missing, "http4k ${runtimeHttp4k.joinToString(".")}")
    }

    private fun compare(
        left: List<Int>,
        right: List<Int>,
    ): Int {
        for (index in 0 until maxOf(left.size, right.size)) {
            val order = left.getOrElse(index) { 0 }.compareTo(right.getOrElse(index) { 0 })
            if (order != 0) return order
        }
        return 0
    }
}
