package io.github.mrlarkyy.http4k.openapi.linkage

import java.io.File

/** The main class files of the module under test, as the linkage build wiring names them. */
object MainClasses {
    private const val CLASSES = "h4oa.linkage.classes"
    private const val SOURCES = "h4oa.linkage.sources"

    /**
     * The class files below the directories of the linkage class path, in path order. Fails when the build wiring is
     * missing, or when the module has source files but no class file; a module without sources gives an empty list.
     */
    fun read(property: (String) -> String? = System::getProperty): List<ByteArray> {
        fun required(name: String): String =
            checkNotNull(property(name)) { "System property $name is not set; the linkage build wiring is lost" }

        val classPath = required(CLASSES)
        val sources = required(SOURCES).toInt()
        val roots = classPath.split(File.pathSeparator).filter { it.isNotEmpty() }.map(::File)
        check(roots.isNotEmpty()) { "System property $CLASSES is empty; the linkage build wiring is lost" }
        val files =
            roots
                .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "class" }.toList() }
                .sortedBy { it.path }
        check(sources == 0 || files.isNotEmpty()) { "$sources source files but no class file under $classPath" }
        return files.map { it.readBytes() }
    }
}
