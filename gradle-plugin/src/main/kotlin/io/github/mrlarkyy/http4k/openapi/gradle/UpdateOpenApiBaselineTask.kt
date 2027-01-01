package io.github.mrlarkyy.http4k.openapi.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.io.File
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Replaces the approved document with the generated one, byte for byte. Registered as `updateOpenApiBaseline`, which no
 * other task runs: ask for it to accept the changes, then commit the baseline. A task of this type that is registered by
 * hand needs both its file properties.
 */
@UntrackedTask(because = "Replaces a file of the project, which other tasks may read")
public abstract class UpdateOpenApiBaselineTask : DefaultTask() {
    /** The generated document. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    public abstract val documentFile: RegularFileProperty

    // Not an OutputFile: a baseline among the resources is read by processResources, which this task depends on.

    /**
     * The approved document, which is replaced, or created with its directories. A symbolic link stays one: the file it
     * leads to is written, also when that file does not exist yet.
     */
    @get:Internal
    public abstract val baselineFile: RegularFileProperty

    /** Writes the baseline. */
    @TaskAction
    protected fun update() {
        val document = documentFile.get().asFile
        val baseline = baselineFile.get().asFile
        requireReplaceable(baseline, document)
        replace(baseline, document)
        logger.lifecycle("Wrote the OpenAPI baseline $baseline, commit it")
    }

    private fun requireReplaceable(
        baseline: File,
        document: File,
    ) {
        if (baseline.isDirectory) {
            throw GradleException(
                "The OpenAPI baseline $baseline is a directory. Set http4kOpenApi.baselineFile to a file.",
            )
        }
        if (baseline.exists() && Files.isSameFile(baseline.toPath(), document.toPath())) {
            throw GradleException(
                "The OpenAPI baseline and the generated document are the same file, $baseline. Set " +
                    "http4kOpenApi.baselineFile or http4kOpenApi.outputFile to another file.",
            )
        }
    }

    /** Through a file beside the baseline, so that an interrupted build does not leave half a document. */
    private fun replace(
        baseline: File,
        document: File,
    ) {
        // A linked baseline stays a link: the file it leads to is replaced.
        val target = if (baseline.exists()) baseline.toPath().toRealPath() else endOfLinks(baseline)
        createFolder(target.parent, baseline)
        // Not createTempFile: its file is readable by the owner only, and the baseline would keep that.
        val copy = target.resolveSibling("${target.fileName}.${UUID.randomUUID()}.tmp")
        try {
            Files.copy(document.toPath(), copy)
            Files.move(copy, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(copy)
        }
    }

    /** Where a [baseline] that leads to no file is to be written: itself, or the missing end of its symbolic links. */
    private fun endOfLinks(baseline: File): Path {
        var path = baseline.toPath().toAbsolutePath()
        var followed = 0
        while (Files.isSymbolicLink(path)) {
            if (followed++ == LINK_LIMIT) {
                throw GradleException(
                    "The OpenAPI baseline $baseline is a symbolic link that leads back to itself, or through more than " +
                        "$LINK_LIMIT links. Point it to a file.",
                )
            }
            // Not normalized: a ".." after a linked folder means the parent of the folder that the link leads to.
            path = path.resolveSibling(Files.readSymbolicLink(path))
        }
        return path
    }

    private fun createFolder(
        folder: Path,
        baseline: File,
    ) {
        try {
            Files.createDirectories(folder)
        } catch (failed: FileSystemException) {
            // The exception differs by system and depth, so what is in the way is looked up.
            val present = generateSequence(folder) { it.parent }.firstOrNull { Files.exists(it, NOFOLLOW_LINKS) }
            if (present == null || Files.isDirectory(present)) throw failed
            throw GradleException(
                "Cannot create the folder of the OpenAPI baseline $baseline: $present is in the way and is not a folder.",
                failed,
            )
        }
    }

    private companion object {
        const val LINK_LIMIT = 40
    }
}
