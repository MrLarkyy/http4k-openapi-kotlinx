package io.github.mrlarkyy.http4k.openapi.core

import io.github.mrlarkyy.http4k.openapi.linkage.ClassFixtures
import io.github.mrlarkyy.http4k.openapi.linkage.ClassFixtures.method
import io.github.mrlarkyy.http4k.openapi.linkage.LinkageScan
import io.github.mrlarkyy.http4k.openapi.linkage.MainClasses
import io.github.mrlarkyy.http4k.openapi.linkage.VersionEntry
import kotlinx.serialization.KSerializer
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertEquals

class CoreLinkageTest {
    private val prefixes = listOf("kotlinx/serialization/")
    private val entry = VersionEntry.current()

    @Test
    fun `main classes only reference serialization members the runtime has`() {
        val problems = LinkageScan.problems(MainClasses.read(), prefixes, CoreLinkageTest::class.java.classLoader, entry)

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
}
