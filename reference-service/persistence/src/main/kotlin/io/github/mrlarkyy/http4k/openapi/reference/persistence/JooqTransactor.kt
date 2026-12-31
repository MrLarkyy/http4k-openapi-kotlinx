package io.github.mrlarkyy.http4k.openapi.reference.persistence

import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.UnitOfWork
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import javax.sql.DataSource

/** Transactions on a Postgres database, each on a connection of [dataSource]. */
public class JooqTransactor(
    dataSource: DataSource,
) : Transactor {
    private val context = DSL.using(dataSource, SQLDialect.POSTGRES)

    override fun <T> inTransaction(block: (UnitOfWork) -> T): T =
        context.transactionResult { configuration -> block(JooqUnitOfWork(configuration.dsl())) }
}
