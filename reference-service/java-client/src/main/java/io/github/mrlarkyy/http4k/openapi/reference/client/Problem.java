package io.github.mrlarkyy.http4k.openapi.reference.client;

import java.util.Objects;

/**
 * A problem details document (RFC 9457).
 *
 * @param type the URI identifying the problem type
 * @param title a short summary of the problem type
 * @param status the response status
 * @param detail an explanation of this occurrence, or null
 */
public record Problem(String type, String title, int status, String detail) {
    public Problem {
        Objects.requireNonNull(type, "Problem.type");
        Objects.requireNonNull(title, "Problem.title");
    }
}
