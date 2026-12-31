package io.github.mrlarkyy.http4k.openapi.linkage

import io.github.mrlarkyy.http4k.openapi.linkage.ClassFixtures.abstractMethod
import io.github.mrlarkyy.http4k.openapi.linkage.ClassFixtures.method
import io.github.mrlarkyy.http4k.openapi.linkage.MemberReference.Kind
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Handle
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinkageCheckTest {
    private val classLoader = LinkageCheckTest::class.java.classLoader

    private fun missing(vararg references: MemberReference) = LinkageCheck.missing(references.toList(), classLoader)

    private fun inaccessible(
        subject: ByteArray,
        vararg library: Pair<String, ByteArray>,
    ) = LinkageCheck.inaccessible(subject, listOf("p/", "t/"), ClassFixtures.loader(mapOf("t/Subject" to subject, *library)))

    private fun inherited(
        subject: ByteArray,
        vararg library: Pair<String, ByteArray>,
    ) = LinkageCheck.inheritedProblems(subject, listOf("p/"), ClassFixtures.loader(mapOf("t/Subject" to subject, *library)))

    private fun MethodVisitor.invokeStatic(
        owner: String,
        name: String,
    ) = visitMethodInsn(Opcodes.INVOKESTATIC, owner, name, "()V", false)

    private fun MethodVisitor.invokeVirtual(
        owner: String,
        name: String,
    ) {
        visitInsn(Opcodes.ACONST_NULL)
        visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, name, "()V", false)
    }

    private fun MethodVisitor.getField(
        owner: String,
        name: String,
    ) {
        visitInsn(Opcodes.ACONST_NULL)
        visitFieldInsn(Opcodes.GETFIELD, owner, name, "I")
    }

    private fun ClassWriter.constructor(access: Int) {
        method("<init>", access = access) {
            visitVarInsn(Opcodes.ALOAD, 0)
            visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
        }
    }

    @Test
    fun `members the caller may not access are reported`() {
        val lib =
            ClassFixtures.define("p/Lib") {
                visitField(Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC, "secret", "I", null, null).visitEnd()
                constructor(Opcodes.ACC_PRIVATE)
                method("hidden", access = Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC)
                method("local", access = Opcodes.ACC_STATIC)
                method("guarded", access = Opcodes.ACC_PROTECTED or Opcodes.ACC_STATIC)
            }
        val subject =
            ClassFixtures.define("t/Subject") {
                method("m") {
                    invokeStatic("p/Lib", "hidden")
                    visitFieldInsn(Opcodes.GETSTATIC, "p/Lib", "secret", "I")
                    visitMethodInsn(Opcodes.INVOKESPECIAL, "p/Lib", "<init>", "()V", false)
                    invokeStatic("p/Lib", "local")
                    invokeStatic("p/Lib", "guarded")
                }
            }

        assertEquals(
            listOf(
                "method p/Lib.hidden()V is private",
                "field p/Lib.secret:I is private",
                "constructor p/Lib.<init>()V is private",
                "method p/Lib.local()V is package-private",
                "method p/Lib.guarded()V is protected",
            ),
            inaccessible(subject, "p/Lib" to lib),
        )
    }

    @Test
    fun `members the JVM lets the caller access are not reported`() {
        val base =
            ClassFixtures.define("p/Base") {
                method("open", access = Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC)
                method("guarded", access = Opcodes.ACC_PROTECTED)
                method("shared", access = Opcodes.ACC_PROTECTED or Opcodes.ACC_STATIC)
            }
        val peer = ClassFixtures.define("t/Peer") { method("local", access = Opcodes.ACC_STATIC) }
        val host =
            ClassFixtures.define("t/Host") {
                visitNestMember("t/Subject")
                method("nest", access = Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC)
            }
        val subject =
            ClassFixtures.define("t/Subject", superName = "p/Base") {
                visitNestHost("t/Host")
                method("own", access = Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC)
                method("m") {
                    invokeStatic("p/Base", "open")
                    invokeVirtual("p/Base", "guarded")
                    invokeVirtual("t/Subject", "guarded")
                    invokeStatic("p/Base", "shared")
                    invokeStatic("t/Peer", "local")
                    invokeStatic("t/Subject", "own")
                    invokeStatic("t/Host", "nest")
                }
            }

        assertEquals(emptyList(), inaccessible(subject, "p/Base" to base, "t/Peer" to peer, "t/Host" to host))
        assertEquals(emptyList(), inherited(subject, "p/Base" to base, "t/Peer" to peer, "t/Host" to host))
    }

    @Test
    fun `an inherited member referenced through an own class is reported when removed or closed`() {
        val lib =
            ClassFixtures.define("p/Lib") {
                visitField(Opcodes.ACC_PRIVATE, "secret", "I", null, null).visitEnd()
                visitField(Opcodes.ACC_STATIC, "shared", "I", null, null).visitEnd()
                visitField(0, "local", "I", null, null).visitEnd()
                method("hidden", access = Opcodes.ACC_PRIVATE)
                method("hiddenStatic", access = Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC)
                method("peer", access = 0)
                method("peerStatic", access = Opcodes.ACC_STATIC)
            }
        val subject =
            ClassFixtures.define("t/Subject", superName = "p/Lib") {
                method("m") {
                    invokeVirtual("t/Subject", "hidden")
                    invokeStatic("t/Subject", "hiddenStatic")
                    invokeVirtual("t/Subject", "peer")
                    invokeStatic("t/Subject", "peerStatic")
                    invokeVirtual("t/Subject", "removed")
                    getField("t/Subject", "secret")
                    visitFieldInsn(Opcodes.GETSTATIC, "t/Subject", "shared", "I")
                    getField("t/Subject", "local")
                }
            }

        assertEquals(
            listOf(
                "method t/Subject.hidden()V is private",
                "method t/Subject.hiddenStatic()V is private",
                "method t/Subject.peer()V is package-private",
                "method t/Subject.peerStatic()V is package-private",
                "method t/Subject.removed()V is missing",
                "field t/Subject.secret:I is private",
                "field t/Subject.shared:I is package-private",
                "field t/Subject.local:I is package-private",
            ),
            inherited(subject, "p/Lib" to lib),
        )
    }

    @Test
    fun `a protected member reached through an own class from a non-subclass is reported`() {
        val lib = ClassFixtures.define("p/Lib") { method("guarded", access = Opcodes.ACC_PROTECTED) }
        val child = ClassFixtures.define("t/Child", superName = "p/Lib")
        val subject = ClassFixtures.define("t/Subject") { method("m") { invokeVirtual("t/Child", "guarded") } }

        assertEquals(
            listOf("method t/Child.guarded()V is protected"),
            inherited(subject, "p/Lib" to lib, "t/Child" to child),
        )
    }

    @Test
    fun `a protected instance member referenced through a sibling class is reported`() {
        val base = ClassFixtures.define("p/Base") { method("guarded", access = Opcodes.ACC_PROTECTED) }
        val sibling = ClassFixtures.define("p/Sibling", superName = "p/Base")
        val subject =
            ClassFixtures.define("t/Subject", superName = "p/Base") {
                method("m") { invokeVirtual("p/Sibling", "guarded") }
            }

        assertEquals(
            listOf("method p/Sibling.guarded()V is protected"),
            inaccessible(subject, "p/Base" to base, "p/Sibling" to sibling),
        )
    }

    @Test
    fun `a class that stopped being public is reported once`() {
        val lib =
            ClassFixtures.define("p/Lib", access = 0) {
                method("a", access = Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC)
                method("b", access = Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC)
            }
        val subject =
            ClassFixtures.define("t/Subject") {
                method("m") {
                    invokeStatic("p/Lib", "a")
                    invokeStatic("p/Lib", "b")
                    visitTypeInsn(Opcodes.CHECKCAST, "p/Lib")
                }
            }

        assertEquals(listOf("class p/Lib is package-private"), inaccessible(subject, "p/Lib" to lib))
    }

    @Test
    fun `a class named only in a descriptor or a protected nested class is not reported`() {
        val hidden = ClassFixtures.define("p/Hidden", access = 0)
        val nested =
            ClassFixtures.define("p/Outer\$Nested") {
                visitInnerClass("p/Outer\$Nested", "p/Outer", "Nested", Opcodes.ACC_PROTECTED or Opcodes.ACC_STATIC)
            }
        val subject =
            ClassFixtures.define("t/Subject") {
                visitField(Opcodes.ACC_PUBLIC, "field", "Lp/Hidden;", null, null).visitEnd()
                method("m", "(Lp/Hidden;)Lp/Hidden;", exceptions = listOf("p/Hidden")) {
                    visitTypeInsn(Opcodes.NEW, "p/Outer\$Nested")
                }
            }

        assertEquals(emptyList(), inaccessible(subject, "p/Hidden" to hidden, "p/Outer\$Nested" to nested))
    }

    @Test
    fun `a private member hides the public one of its superclass`() {
        val base = ClassFixtures.define("p/Base") { method("f", access = Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC) }
        val lib =
            ClassFixtures.define("p/Lib", superName = "p/Base") {
                method("f", access = Opcodes.ACC_PRIVATE or Opcodes.ACC_STATIC)
            }
        val subject = ClassFixtures.define("t/Subject") { method("m") { invokeStatic("p/Lib", "f") } }

        assertEquals(listOf("method p/Lib.f()V is private"), inaccessible(subject, "p/Base" to base, "p/Lib" to lib))
    }

    @Test
    fun `a static interface method is not inherited by an implementing class`() {
        val reference = MemberReference("java/util/ArrayList", "of", "()Ljava/util/List;", Kind.METHOD)

        assertEquals(listOf("method java/util/ArrayList.of()Ljava/util/List;"), missing(reference))
    }

    @Test
    fun `only a public instance method implements an interface method`() {
        val api =
            ClassFixtures.defineInterface("p/Api") {
                abstractMethod("pause", "()V")
                abstractMethod("run", "()V")
                abstractMethod("stop", "()V")
            }
        val impl =
            ClassFixtures.define("t/Impl", interfaces = listOf("p/Api")) {
                method("pause", access = 0)
                method("run", access = Opcodes.ACC_PRIVATE)
                method("stop", access = Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC)
            }
        val loader = ClassFixtures.loader(mapOf("p/Api" to api, "t/Impl" to impl))

        assertEquals(
            listOf(
                "abstract method p/Api.pause()V is not implemented by t/Impl",
                "abstract method p/Api.run()V is not implemented by t/Impl",
                "abstract method p/Api.stop()V is not implemented by t/Impl",
            ),
            LinkageCheck.unimplemented("t/Impl", listOf("p/"), loader),
        )
    }

    @Test
    fun `an abstract re-declaration hides the default of the parent interface`() {
        val parent = ClassFixtures.defineInterface("p/Parent") { method("run") }
        val child =
            ClassFixtures.define(
                "p/Child",
                access = Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT,
                interfaces = listOf("p/Parent"),
            ) { abstractMethod("run", "()V") }
        val impl = ClassFixtures.define("t/Impl", interfaces = listOf("p/Child"))
        val loader = ClassFixtures.loader(mapOf("p/Parent" to parent, "p/Child" to child, "t/Impl" to impl))

        assertEquals(
            listOf("abstract method p/Child.run()V is not implemented by t/Impl"),
            LinkageCheck.unimplemented("t/Impl", listOf("p/"), loader),
        )
    }

    @Test
    fun `existing method resolves and absent method is reported`() {
        val present = MemberReference("java/lang/String", "length", "()I", Kind.METHOD)
        val absent = MemberReference("java/lang/String", "nope", "()V", Kind.METHOD)

        assertEquals(listOf(absent.toString()), missing(present, absent))
    }

    @Test
    fun `missing class is reported once for several members`() {
        val first = MemberReference("java/lang/Nope", "a", "()V", Kind.METHOD)
        val second = MemberReference("java/lang/Nope", "b", "()V", Kind.METHOD)

        assertEquals(listOf("class java/lang/Nope"), missing(first, second))
    }

    @Test
    fun `methods inherited from a superclass and an interface resolve`() {
        val fromSuperclass = MemberReference("java/util/ArrayList", "hashCode", "()I", Kind.METHOD)
        val fromInterface = MemberReference("java/util/ArrayList", "forEach", "(Ljava/util/function/Consumer;)V", Kind.METHOD)

        assertTrue(missing(fromSuperclass, fromInterface).isEmpty())
    }

    @Test
    fun `constructors resolve by exact descriptor`() {
        val present = MemberReference("java/lang/StringBuilder", "<init>", "(Ljava/lang/String;)V", Kind.CONSTRUCTOR)
        val absent = MemberReference("java/lang/StringBuilder", "<init>", "(Ljava/util/UUID;)V", Kind.CONSTRUCTOR)

        assertEquals(listOf(absent.toString()), missing(present, absent))
    }

    @Test
    fun `fields resolve by name and descriptor`() {
        val present = MemberReference("java/lang/System", "out", "Ljava/io/PrintStream;", Kind.FIELD)
        val wrongDescriptor = MemberReference("java/lang/System", "out", "Ljava/lang/String;", Kind.FIELD)

        assertEquals(listOf(wrongDescriptor.toString()), missing(present, wrongDescriptor))
    }

    @Test
    fun `field instructions are collected`() {
        val bytes =
            ClassFixtures.define("t/Subject") {
                method("m") {
                    visitFieldInsn(Opcodes.GETSTATIC, "p/Lib", "f", "I")
                    visitFieldInsn(Opcodes.GETSTATIC, "q/Other", "g", "I")
                }
            }

        assertEquals(setOf(MemberReference("p/Lib", "f", "I", Kind.FIELD)), LinkageCheck.references(bytes, listOf("p/")))
    }

    @Test
    fun `invokedynamic handles are collected by kind`() {
        val bootstrap = Handle(Opcodes.H_INVOKESTATIC, "p/Boot", "bootstrap", "()V", false)
        val bytes =
            ClassFixtures.define("t/Subject") {
                method("m") {
                    visitInvokeDynamicInsn(
                        "run",
                        "()V",
                        bootstrap,
                        Handle(Opcodes.H_GETSTATIC, "p/Lib", "f", "I", false),
                        Handle(Opcodes.H_NEWINVOKESPECIAL, "p/Lib", "<init>", "()V", false),
                        Handle(Opcodes.H_INVOKEVIRTUAL, "p/Lib", "call", "()V", false),
                        Type.getMethodType("(Lp/Arg;)V"),
                    )
                    visitLdcInsn(Handle(Opcodes.H_INVOKEVIRTUAL, "p/Lib", "constant", "()V", false))
                }
            }

        val references = LinkageCheck.references(bytes, listOf("p/"))

        assertEquals(
            setOf(
                MemberReference("p/Boot", "bootstrap", "()V", Kind.METHOD),
                MemberReference("p/Lib", "f", "I", Kind.FIELD),
                MemberReference("p/Lib", "<init>", "()V", Kind.CONSTRUCTOR),
                MemberReference("p/Lib", "call", "()V", Kind.METHOD),
                MemberReference("p/Arg", "", "", Kind.CLASS),
                MemberReference("p/Lib", "constant", "()V", Kind.METHOD),
            ),
            references,
        )
    }

    @Test
    fun `a lambda for a library interface records the interface method it implements`() {
        val metafactory =
            Handle(
                Opcodes.H_INVOKESTATIC,
                "java/lang/invoke/LambdaMetafactory",
                "metafactory",
                "(Ljava/lang/invoke/MethodHandles\$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;" +
                    "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)" +
                    "Ljava/lang/invoke/CallSite;",
                false,
            )

        fun lambdaCaller(
            name: String,
            descriptor: String,
        ) = ClassFixtures.define("t/Subject") {
            method("m") {
                visitInvokeDynamicInsn(
                    name,
                    "()Ljava/lang/Runnable;",
                    metafactory,
                    Type.getMethodType(descriptor),
                    Handle(Opcodes.H_INVOKESTATIC, "t/Subject", "body", "()V", false),
                    Type.getMethodType(descriptor),
                )
            }
        }

        val present = LinkageCheck.references(lambdaCaller("run", "()V"), listOf("java/lang/Runnable"))
        val absent = LinkageCheck.references(lambdaCaller("nope", "()V"), listOf("java/lang/Runnable"))

        assertEquals(
            setOf(
                MemberReference("java/lang/Runnable", "", "", Kind.CLASS),
                MemberReference("java/lang/Runnable", "run", "()V", Kind.METHOD),
            ),
            present,
        )
        assertEquals(listOf("method java/lang/Runnable.nope()V"), missing(*absent.toTypedArray()))
        assertTrue(missing(*present.toTypedArray()).isEmpty())
    }

    @Test
    fun `class references from supertypes, signatures and instructions are collected`() {
        val bytes =
            ClassFixtures.define("t/Subject", superName = "p/Base", interfaces = listOf("p/Iface")) {
                visitField(Opcodes.ACC_PUBLIC, "field", "[Lp/FieldType;", null, null).visitEnd()
                method("m", "(Lp/Param;)Lp/Ret;", exceptions = listOf("p/Boom")) {
                    val start = Label()
                    val end = Label()
                    val handler = Label()
                    visitTryCatchBlock(start, end, handler, "p/Caught")
                    visitLabel(start)
                    visitTypeInsn(Opcodes.NEW, "p/New")
                    visitTypeInsn(Opcodes.ANEWARRAY, "p/Arr")
                    visitTypeInsn(Opcodes.CHECKCAST, "p/Cast")
                    visitTypeInsn(Opcodes.INSTANCEOF, "p/Inst")
                    visitLdcInsn(Type.getObjectType("p/Lit"))
                    visitMultiANewArrayInsn("[[Lp/Multi;", 2)
                    visitLabel(end)
                    visitLabel(handler)
                }
            }

        val references = LinkageCheck.references(bytes, listOf("p/"))

        assertTrue(references.all { it.kind == Kind.CLASS })
        assertEquals(
            setOf(
                "p/Base",
                "p/Iface",
                "p/FieldType",
                "p/Param",
                "p/Ret",
                "p/Boom",
                "p/Caught",
                "p/New",
                "p/Arr",
                "p/Cast",
                "p/Inst",
                "p/Lit",
                "p/Multi",
            ),
            references.map { it.owner }.toSet(),
        )
    }

    @Test
    fun `interface methods resolve against Object`() {
        val fromObject = MemberReference("java/lang/Runnable", "hashCode", "()I", Kind.METHOD)

        assertTrue(missing(fromObject).isEmpty())
    }

    @Test
    fun `a class that cannot be linked is reported as a missing class`() {
        val loader = ClassFixtures.loader(mapOf("t/Sub" to ClassFixtures.define("t/Sub", superName = "t/Gone")))

        val result = LinkageCheck.missing(listOf(MemberReference("t/Sub", "m", "()V", Kind.METHOD)), loader)

        assertEquals(listOf("class t/Sub"), result)
    }

    @Test
    fun `a member whose types cannot be resolved is reported as missing`() {
        val broken = ClassFixtures.define("t/Broken") { method("m", "(Lt/Gone;)V") }
        val loader = ClassFixtures.loader(mapOf("t/Broken" to broken))
        val reference = MemberReference("t/Broken", "m", "(Lt/Gone;)V", Kind.METHOD)

        assertEquals(listOf(reference.toString()), LinkageCheck.missing(listOf(reference), loader))
    }

    @Test
    fun `an abstract method of a library supertype that a class does not implement is reported`() {
        val api = ClassFixtures.defineInterface("p/Api") { abstractMethod("renamed", "()V") }
        val impl = ClassFixtures.define("t/Impl", interfaces = listOf("p/Api")) { method("run") }
        val loader = ClassFixtures.loader(mapOf("p/Api" to api, "t/Impl" to impl))

        assertEquals(
            listOf("abstract method p/Api.renamed()V is not implemented by t/Impl"),
            LinkageCheck.unimplemented("t/Impl", listOf("p/"), loader),
        )
    }

    @Test
    fun `an implemented abstract method, an abstract class and foreign supertypes are not reported`() {
        val api = ClassFixtures.defineInterface("p/Api") { abstractMethod("run", "()V") }
        val implemented = ClassFixtures.define("t/Impl", interfaces = listOf("p/Api")) { method("run") }
        val abstractImpl =
            ClassFixtures.define("t/Abs", Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, interfaces = listOf("p/Api"))
        val loader = ClassFixtures.loader(mapOf("p/Api" to api, "t/Impl" to implemented, "t/Abs" to abstractImpl))

        assertTrue(LinkageCheck.unimplemented("t/Impl", listOf("p/"), loader).isEmpty())
        assertTrue(LinkageCheck.unimplemented("t/Abs", listOf("p/"), loader).isEmpty())
        assertTrue(LinkageCheck.unimplemented("t/Impl", listOf("other/"), loader).isEmpty())
    }

    @Test
    fun `a class that cannot be loaded is reported by the abstract method check`() {
        val loader = ClassFixtures.loader(mapOf("t/Sub" to ClassFixtures.define("t/Sub", superName = "t/Gone")))

        val result = LinkageCheck.unimplemented("t/Sub", listOf("p/"), loader)

        assertEquals(1, result.size)
        assertTrue(result.single().startsWith("class t/Sub cannot be loaded"), result.single())
    }
}
