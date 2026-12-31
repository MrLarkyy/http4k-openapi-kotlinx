package io.github.mrlarkyy.http4k.openapi.reference.domain.port

/** Runs work in a transaction. */
public interface Transactor {
    /** Commits everything [block] wrote when it returns, and nothing of it when it throws. */
    public fun <T> inTransaction(block: (UnitOfWork) -> T): T
}
