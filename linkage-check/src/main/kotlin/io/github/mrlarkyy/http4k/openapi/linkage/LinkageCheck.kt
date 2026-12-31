package io.github.mrlarkyy.http4k.openapi.linkage

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.Handle
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Checks that the classes and members a compiled class refers to exist on the running classpath and are
 * accessible to it, and that it implements the abstract methods of the supertypes it extends.
 * Resolution is by owner, name and exact descriptor, as the JVM links them.
 *
 * Limit: Kotlin `internal` is public in bytecode. A member that turns from public to internal is only found
 * when the compiler mangles its name (it is then missing); for classes, constructors and fields the change is
 * not reported, and the JVM does not reject the access either. A member that changes between static and
 * instance, or an owner that changes between class and interface, keeping name and descriptor, is not detected,
 * nor are two unrelated interface defaults for one method. A protected instance method called through a
 * receiver typed as the base class is reported only as the `VerifyError` of the calling class, not as a member,
 * and is not reported when the calling class is abstract or an interface.
 */
object LinkageCheck {
    private const val ASM_API = Opcodes.ASM9
    private const val LAMBDA_METAFACTORY = "java/lang/invoke/LambdaMetafactory"

    /** Member references in [classBytes] whose owner internal name starts with one of [ownerPrefixes]. */
    fun references(
        classBytes: ByteArray,
        ownerPrefixes: List<String>,
    ): Set<MemberReference> = scan(classBytes, ownerPrefixes)

    /**
     * Returns every reference with a prefixed owner and adds to [accessChecked] those the JVM access-checks: all
     * but the classes named only in field or method descriptors and `throws` clauses. Method and field references
     * with any other owner go to [outside].
     */
    private fun scan(
        classBytes: ByteArray,
        ownerPrefixes: List<String>,
        accessChecked: MutableSet<MemberReference> = LinkedHashSet(),
        outside: MutableSet<MemberReference> = LinkedHashSet(),
    ): Set<MemberReference> {
        val found = LinkedHashSet<MemberReference>()

        fun add(
            owner: String,
            name: String,
            descriptor: String,
            kind: MemberReference.Kind,
            checked: Boolean = true,
        ) {
            if (ownerPrefixes.any { owner.startsWith(it) }) {
                val reference = MemberReference(owner, name, descriptor, kind)
                found += reference
                if (checked) accessChecked += reference
            } else if (kind == MemberReference.Kind.METHOD || kind == MemberReference.Kind.FIELD) {
                outside += MemberReference(owner, name, descriptor, kind)
            }
        }

        fun addType(
            type: Type,
            checked: Boolean = true,
        ) {
            when (type.sort) {
                Type.ARRAY -> {
                    addType(type.elementType, checked)
                }

                Type.OBJECT -> {
                    add(type.internalName, "", "", MemberReference.Kind.CLASS, checked)
                }

                Type.METHOD -> {
                    type.argumentTypes.forEach { addType(it, checked) }
                    addType(type.returnType, checked)
                }
            }
        }

        fun addClass(
            internalName: String,
            checked: Boolean = true,
        ) = addType(Type.getObjectType(internalName), checked)

        fun addHandle(handle: Handle) {
            val kind =
                when (handle.tag) {
                    Opcodes.H_GETFIELD, Opcodes.H_GETSTATIC, Opcodes.H_PUTFIELD, Opcodes.H_PUTSTATIC -> MemberReference.Kind.FIELD
                    Opcodes.H_NEWINVOKESPECIAL -> MemberReference.Kind.CONSTRUCTOR
                    else -> MemberReference.Kind.METHOD
                }
            add(handle.owner, handle.name, handle.desc, kind)
        }

        val methodVisitor =
            object : MethodVisitor(ASM_API) {
                override fun visitFieldInsn(
                    opcode: Int,
                    owner: String,
                    name: String,
                    descriptor: String,
                ) = add(owner, name, descriptor, MemberReference.Kind.FIELD)

                override fun visitMethodInsn(
                    opcode: Int,
                    owner: String,
                    name: String,
                    descriptor: String,
                    isInterface: Boolean,
                ) = add(
                    owner,
                    name,
                    descriptor,
                    if (name == "<init>") MemberReference.Kind.CONSTRUCTOR else MemberReference.Kind.METHOD,
                )

                override fun visitInvokeDynamicInsn(
                    name: String,
                    descriptor: String,
                    bootstrapMethodHandle: Handle,
                    vararg bootstrapMethodArguments: Any?,
                ) {
                    addHandle(bootstrapMethodHandle)
                    addType(Type.getMethodType(descriptor))
                    // A lambda for a SAM interface leaves no class file, so the interface method it implements is recorded here.
                    val samType = bootstrapMethodArguments.firstOrNull() as? Type
                    val returnType = Type.getReturnType(descriptor)
                    if (bootstrapMethodHandle.owner == LAMBDA_METAFACTORY &&
                        samType != null &&
                        samType.sort == Type.METHOD &&
                        returnType.sort == Type.OBJECT
                    ) {
                        add(returnType.internalName, name, samType.descriptor, MemberReference.Kind.METHOD)
                    }
                    bootstrapMethodArguments.forEach {
                        when (it) {
                            is Handle -> addHandle(it)
                            is Type -> addType(it)
                        }
                    }
                }

                override fun visitTypeInsn(
                    opcode: Int,
                    type: String,
                ) = addClass(type)

                override fun visitMultiANewArrayInsn(
                    descriptor: String,
                    numDimensions: Int,
                ) = addType(Type.getType(descriptor))

                override fun visitLdcInsn(value: Any?) {
                    when (value) {
                        is Type -> addType(value)
                        is Handle -> addHandle(value)
                    }
                }

                override fun visitTryCatchBlock(
                    start: Label,
                    end: Label,
                    handler: Label,
                    type: String?,
                ) {
                    if (type != null) addClass(type)
                }
            }

        ClassReader(classBytes).accept(
            object : ClassVisitor(ASM_API) {
                override fun visit(
                    version: Int,
                    access: Int,
                    name: String,
                    signature: String?,
                    superName: String?,
                    interfaces: Array<out String>?,
                ) {
                    if (superName != null) addClass(superName)
                    interfaces?.forEach { addClass(it) }
                }

                override fun visitField(
                    access: Int,
                    name: String,
                    descriptor: String,
                    signature: String?,
                    value: Any?,
                ): FieldVisitor? {
                    addType(Type.getType(descriptor), checked = false)
                    return null
                }

                override fun visitMethod(
                    access: Int,
                    name: String,
                    descriptor: String,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor {
                    addType(Type.getMethodType(descriptor), checked = false)
                    exceptions?.forEach { addClass(it, checked = false) }
                    return methodVisitor
                }
            },
            0,
        )
        return found
    }

    /** The references in [references] that [classLoader] cannot resolve; a missing class is reported once. */
    fun missing(
        references: Collection<MemberReference>,
        classLoader: ClassLoader,
    ): List<String> {
        val result = ArrayList<String>()
        val reportedClasses = HashSet<String>()
        val loaded = HashMap<String, Class<*>?>()
        for (reference in references) {
            val type = loaded.getOrPut(reference.owner) { load(reference.owner, classLoader) }
            when {
                type == null -> {
                    if (reportedClasses.add(reference.owner)) result += "class ${reference.owner}"
                }

                reference.kind != MemberReference.Kind.CLASS && find(type, reference) == null -> {
                    result += reference.toString()
                }
            }
        }
        return result
    }

    /**
     * Classes and members referenced by [classBytes], with an owner starting with one of [ownerPrefixes], that
     * exist but that the class may not access (JVMS 5.4.4), as the JVM would fail with an `IllegalAccessError`.
     * An inaccessible class is reported once and its members are skipped; absent ones are left to [missing].
     * A class that cannot be loaded is reported as such.
     */
    fun inaccessible(
        classBytes: ByteArray,
        ownerPrefixes: List<String>,
        classLoader: ClassLoader,
    ): List<String> {
        val checked = LinkedHashSet<MemberReference>()
        scan(classBytes, ownerPrefixes, checked)
        val className = ClassReader(classBytes).className
        val caller =
            try {
                Class.forName(className.replace('/', '.'), false, classLoader)
            } catch (error: ClassNotFoundException) {
                return listOf(cannotLoad(className, error))
            } catch (error: LinkageError) {
                return listOf(cannotLoad(className, error))
            }
        val result = ArrayList<String>()
        val reportedClasses = HashSet<String>()
        val loaded = HashMap<String, Class<*>?>()
        for (reference in checked) {
            val type = loaded.getOrPut(reference.owner) { load(reference.owner, classLoader) } ?: continue
            val classLevel = AccessCheck.denied(type, caller)
            if (classLevel != null) {
                if (reportedClasses.add(reference.owner)) result += "class ${reference.owner} is $classLevel"
            } else if (reference.kind != MemberReference.Kind.CLASS) {
                val member = find(type, reference) ?: continue
                AccessCheck.denied(member, type, caller)?.let { result += "$reference is $it" }
            }
        }
        return result
    }

    /**
     * Method and field references of [classBytes] whose owner is outside [ownerPrefixes] but has a supertype
     * inside them, so that they can resolve into the library: those found nowhere are reported as missing, and
     * those declared by a prefixed type are access-checked. A class that cannot be inspected is reported as such;
     * a caller that cannot be loaded is left to [inaccessible].
     */
    fun inheritedProblems(
        classBytes: ByteArray,
        ownerPrefixes: List<String>,
        classLoader: ClassLoader,
    ): List<String> {
        val outside = LinkedHashSet<MemberReference>()
        scan(classBytes, ownerPrefixes, outside = outside)
        val caller = load(ClassReader(classBytes).className, classLoader) ?: return emptyList()
        val result = ArrayList<String>()
        for (reference in outside) {
            val owner = load(reference.owner, classLoader) ?: continue
            if (supertypes(owner).none { isPrefixed(it, ownerPrefixes) }) continue
            try {
                val member =
                    if (reference.kind == MemberReference.Kind.FIELD) findField(owner, reference) else findMethod(owner, reference)
                if (member == null) {
                    result += "$reference is missing"
                } else if (isPrefixed(member.declaringClass, ownerPrefixes)) {
                    AccessCheck.denied(member, owner, caller)?.let { result += "$reference is $it" }
                }
            } catch (error: LinkageError) {
                result += "class ${reference.owner} cannot be inspected: $error"
            }
        }
        return result.distinct()
    }

    /**
     * Abstract methods of [className]'s supertypes whose owner starts with one of [ownerPrefixes] that the
     * class does not implement, as the JVM would fail with an `AbstractMethodError` on a call, or with an
     * `IllegalAccessError` when an interface method is implemented by a method that is not public. Abstract
     * classes and interfaces are skipped; a class that cannot be loaded is reported as such.
     */
    fun unimplemented(
        className: String,
        ownerPrefixes: List<String>,
        classLoader: ClassLoader,
    ): List<String> {
        val type =
            try {
                Class.forName(className.replace('/', '.'), false, classLoader)
            } catch (error: ClassNotFoundException) {
                return listOf(cannotLoad(className, error))
            } catch (error: LinkageError) {
                return listOf(cannotLoad(className, error))
            }
        if (type.isInterface || Modifier.isAbstract(type.modifiers)) return emptyList()
        return try {
            val classes = superclasses(type)
            val interfaces = superinterfaces(classes)
            val inClasses = inheritableBySignature(classes)
            val inInterfaces = inheritableBySignature(interfaces)
            (classes + interfaces)
                .filter { isPrefixed(it, ownerPrefixes) }
                .flatMap { owner ->
                    owner.declaredMethods
                        .filter { Modifier.isAbstract(it.modifiers) }
                        .filterNot { abstract ->
                            val signature = signature(abstract)
                            val selected = inClasses[signature]?.first() ?: inInterfaces[signature]?.let(::selectedDefault)
                            selected != null &&
                                !Modifier.isAbstract(selected.modifiers) &&
                                (!owner.isInterface || Modifier.isPublic(selected.modifiers))
                        }.map { "abstract method ${owner.name.replace('.', '/')}.${signature(it)} is not implemented by $className" }
                }.distinct()
                .sorted()
        } catch (error: LinkageError) {
            listOf("class $className cannot be inspected: $error")
        }
    }

    private fun load(
        internalName: String,
        classLoader: ClassLoader,
    ): Class<*>? =
        try {
            Class.forName(internalName.replace('/', '.'), false, classLoader)
        } catch (_: ClassNotFoundException) {
            null
        } catch (_: LinkageError) {
            null
        }

    private fun cannotLoad(
        className: String,
        error: Throwable,
    ): String = "class $className cannot be loaded: $error"

    /** The member [reference] resolves to on [type]; null for a class, an absent member or one that cannot be linked. */
    private fun find(
        type: Class<*>,
        reference: MemberReference,
    ): Member? =
        try {
            when (reference.kind) {
                MemberReference.Kind.CLASS -> {
                    null
                }

                MemberReference.Kind.CONSTRUCTOR -> {
                    type.declaredConstructors.firstOrNull {
                        methodDescriptor(it.parameterTypes, Void.TYPE) == reference.descriptor
                    }
                }

                MemberReference.Kind.METHOD -> {
                    findMethod(type, reference)
                }

                MemberReference.Kind.FIELD -> {
                    findField(type, reference)
                }
            }
        } catch (_: LinkageError) {
            null
        }

    /** JVMS 5.4.3.3 and 5.4.3.4: superclasses come first; private and static interface methods are not inherited. */
    private fun findMethod(
        type: Class<*>,
        reference: MemberReference,
    ): Method? {
        val classes = superclasses(type)
        return classes.firstNotNullOfOrNull { declaredMethod(it, reference) }
            ?: Any::class.java
                .takeIf { type.isInterface }
                ?.let { declaredMethod(it, reference) }
                ?.takeIf { Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers) }
            ?: superinterfaces(classes).firstNotNullOfOrNull { parent ->
                declaredMethod(parent, reference)?.takeIf { isInheritableInstanceMethod(it) }
            }
    }

    /** JVMS 5.4.3.2: the class itself, then its superinterfaces, then its superclass. */
    private fun findField(
        type: Class<*>,
        reference: MemberReference,
    ): Field? =
        type.declaredFields.firstOrNull { it.name == reference.name && it.type.descriptor() == reference.descriptor }
            ?: type.interfaces.firstNotNullOfOrNull { findField(it, reference) }
            ?: type.superclass?.let { findField(it, reference) }

    private fun declaredMethod(
        owner: Class<*>,
        reference: MemberReference,
    ): Method? =
        owner.declaredMethods.firstOrNull {
            it.name == reference.name && methodDescriptor(it.parameterTypes, it.returnType) == reference.descriptor
        }

    private fun isInheritableInstanceMethod(method: Method): Boolean =
        !Modifier.isPrivate(method.modifiers) && !Modifier.isStatic(method.modifiers)

    /** The inheritable instance methods of [types] by name and descriptor, in the order of [types]. */
    private fun inheritableBySignature(types: Collection<Class<*>>): Map<String, List<Method>> =
        types
            .flatMap { owner -> owner.declaredMethods.filter { isInheritableInstanceMethod(it) } }
            .groupBy(::signature)

    /** JVMS 5.4.6: the concrete method among the maximally-specific ones; an abstract re-declaration hides a default. */
    private fun selectedDefault(candidates: List<Method>): Method? =
        candidates
            .filter { candidate ->
                candidates.none { it !== candidate && candidate.declaringClass.isAssignableFrom(it.declaringClass) }
            }.firstOrNull { !Modifier.isAbstract(it.modifiers) }

    private fun signature(method: Method): String = method.name + methodDescriptor(method.parameterTypes, method.returnType)

    private fun supertypes(type: Class<*>): List<Class<*>> {
        val classes = superclasses(type)
        return classes + superinterfaces(classes)
    }

    private fun isPrefixed(
        type: Class<*>,
        ownerPrefixes: List<String>,
    ): Boolean = ownerPrefixes.any { type.name.replace('.', '/').startsWith(it) }

    private fun superclasses(type: Class<*>): List<Class<*>> = generateSequence(type) { it.superclass }.toList()

    private fun superinterfaces(classes: List<Class<*>>): Set<Class<*>> {
        val interfaces = LinkedHashSet<Class<*>>()

        fun collect(candidate: Class<*>) {
            for (parent in candidate.interfaces) {
                if (interfaces.add(parent)) collect(parent)
            }
        }
        classes.forEach(::collect)
        return interfaces
    }

    private fun methodDescriptor(
        parameters: Array<Class<*>>,
        returnType: Class<*>,
    ): String = parameters.joinToString("", "(", ")") { it.descriptor() } + returnType.descriptor()

    private fun Class<*>.descriptor(): String =
        when {
            this == Void.TYPE -> "V"
            this == Integer.TYPE -> "I"
            this == java.lang.Long.TYPE -> "J"
            this == java.lang.Boolean.TYPE -> "Z"
            this == java.lang.Byte.TYPE -> "B"
            this == java.lang.Short.TYPE -> "S"
            this == java.lang.Character.TYPE -> "C"
            this == java.lang.Float.TYPE -> "F"
            this == java.lang.Double.TYPE -> "D"
            isArray -> name.replace('.', '/')
            else -> "L${name.replace('.', '/')};"
        }
}
