package io.github.mrlarkyy.http4k.extras.problem

/**
 * A [ProblemMapper] for exceptions of type [E] and its subtypes.
 *
 * ```kotlin
 * ProblemDetailsFilter(listOf(problemFor<NoSuchElementException> { Problem(Status.NOT_FOUND) }))
 * ```
 */
public inline fun <reified E : Exception> problemFor(crossinline problem: (E) -> Problem): ProblemMapper =
    ProblemMapper { _, error -> if (error is E) problem(error) else null }
