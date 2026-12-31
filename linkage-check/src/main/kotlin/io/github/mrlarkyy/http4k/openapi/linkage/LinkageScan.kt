package io.github.mrlarkyy.http4k.openapi.linkage

import org.objectweb.asm.ClassReader

/** Runs every [LinkageCheck] over a set of class files. */
object LinkageScan {
    /**
     * The missing, inaccessible and unimplemented members of [classes] for owners starting with one of
     * [ownerPrefixes], as sorted entries that each name [entry], the referring class and the problem. An entry
     * that carries a JVM error, such as a `VerifyError` or an `IllegalAccessError`, can span several lines.
     */
    fun problems(
        classes: List<ByteArray>,
        ownerPrefixes: List<String>,
        classLoader: ClassLoader,
        entry: VersionEntry,
    ): List<String> =
        classes
            .flatMap { bytes ->
                val className = ClassReader(bytes).className
                val missing =
                    LinkageCheck
                        .missing(LinkageCheck.references(bytes, ownerPrefixes), classLoader)
                        .map { "$it is missing" }
                val others =
                    LinkageCheck.inaccessible(bytes, ownerPrefixes, classLoader) +
                        LinkageCheck.inheritedProblems(bytes, ownerPrefixes, classLoader) +
                        LinkageCheck.unimplemented(className, ownerPrefixes, classLoader)
                (missing + others).map { "$entry: $className -> $it" }
            }.distinct()
            .sorted()
}
