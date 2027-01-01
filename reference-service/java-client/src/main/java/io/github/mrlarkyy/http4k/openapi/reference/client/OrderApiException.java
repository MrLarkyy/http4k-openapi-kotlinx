package io.github.mrlarkyy.http4k.openapi.reference.client;

/** The service answered a request with an error status. */
public final class OrderApiException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final int status;
    private final transient Problem problem;

    OrderApiException(String request, int status, Problem problem) {
        super(request + " answered " + status + " " + problem.title()
                + (problem.detail() == null ? "" : ": " + problem.detail()));
        this.status = status;
        this.problem = problem;
    }

    /** The status of the response. */
    public int status() {
        return status;
    }

    /** The problem the service described, or a generic one if the response held no problem document. */
    public Problem problem() {
        return problem;
    }
}
