package io.github.mrlarkyy.http4k.extras.problem

import org.http4k.core.Request

/** Maps an exception to a [Problem]. Register mappers with [ProblemDetailsFilter]. */
public fun interface ProblemMapper {
    /** Returns the problem for [error] raised while handling [request], or null when this mapper does not handle it. */
    public fun map(
        request: Request,
        error: Exception,
    ): Problem?
}
