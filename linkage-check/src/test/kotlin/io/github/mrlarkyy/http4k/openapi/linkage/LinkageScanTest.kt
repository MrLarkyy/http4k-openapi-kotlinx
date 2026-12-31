package io.github.mrlarkyy.http4k.openapi.linkage

import io.github.mrlarkyy.http4k.openapi.linkage.ClassFixtures.method
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class LinkageScanTest {
    @Test
    fun `an inaccessible member is reported with class, member and entry`() {
        val library = ClassFixtures.define("p/Lib") { method("f", access = Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC) }
        val subject =
            ClassFixtures.define("t/Subject") {
                method("call") { visitMethodInsn(Opcodes.INVOKESTATIC, "p/Lib", "f", "()V", false) }
            }
        val loader = ClassFixtures.loader(mapOf("p/Lib" to library, "t/Subject" to subject))
        val entry = VersionEntry("newest", "6.61.0.0", "1.13.0")

        val problems = LinkageScan.problems(listOf(subject), listOf("p/"), loader, entry)

        assertEquals(
            listOf("newest (http4k 6.61.0.0, kotlinx.serialization 1.13.0): t/Subject -> method p/Lib.f()V is private"),
            problems,
        )
    }

    @Test
    fun `a protected call through a base-typed receiver is reported as a verification failure`() {
        val library = ClassFixtures.define("p/Base") { method("guarded", access = Opcodes.ACC_PROTECTED) }
        val subject =
            ClassFixtures.define("t/Subject", superName = "p/Base") {
                method("call", "(Lp/Base;)V") {
                    visitVarInsn(Opcodes.ALOAD, 1)
                    visitMethodInsn(Opcodes.INVOKEVIRTUAL, "p/Base", "guarded", "()V", false)
                }
            }
        val loader = ClassFixtures.loader(mapOf("p/Base" to library, "t/Subject" to subject))
        val entry = VersionEntry("newest", "6.61.0.0", "1.13.0")

        val problems = LinkageScan.problems(listOf(subject), listOf("p/"), loader, entry)

        assertContains(problems.single(), "t/Subject -> class t/Subject cannot be inspected: java.lang.VerifyError")
    }
}
