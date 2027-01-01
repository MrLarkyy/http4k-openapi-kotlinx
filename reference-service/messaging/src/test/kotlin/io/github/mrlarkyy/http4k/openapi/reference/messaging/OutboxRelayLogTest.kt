package io.github.mrlarkyy.http4k.openapi.reference.messaging

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.ThrowableProxyUtil
import ch.qos.logback.core.read.ListAppender
import io.github.mrlarkyy.http4k.openapi.reference.persistence.OutboxStore
import io.github.mrlarkyy.http4k.openapi.reference.persistence.generated.Tables.OUTBOX_EVENT
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import org.jooq.tools.jdbc.MockConnection
import org.jooq.tools.jdbc.MockDataProvider
import org.jooq.tools.jdbc.MockResult
import org.slf4j.LoggerFactory
import java.lang.reflect.Proxy
import java.sql.SQLException
import java.util.UUID
import java.util.concurrent.CompletableFuture
import javax.sql.DataSource
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

private const val CUSTOMER_DATA = "customer-3c9d8b0e"

class OutboxRelayLogTest {
    private val logger = LoggerFactory.getLogger(OutboxRelay::class.java) as Logger
    private val appender = ListAppender<ILoggingEvent>().apply { start() }.also(logger::addAppender)

    @AfterTest
    fun detach() {
        logger.detachAppender(appender)
    }

    @Test
    fun `a failed publication is logged without the message of its cause`() {
        val relay =
            OutboxRelay(OutboxStore(database(onePendingEvent())), {
                CompletableFuture.failedFuture<Unit>(IllegalStateException("cannot send $CUSTOMER_DATA"))
            })

        relay.publishBatch()

        val logged = logged()
        assertContains(logged, "java.lang.IllegalStateException")
        assertFalse(CUSTOMER_DATA in logged)
    }

    @Test
    fun `a failed batch is logged without the message of the database`() {
        lateinit var relay: OutboxRelay
        val failing =
            MockDataProvider {
                // Ends run() after the warning of this batch.
                relay.close()
                throw SQLException("Key (customer_id)=($CUSTOMER_DATA) already exists", "23505")
            }
        relay = OutboxRelay(OutboxStore(database(failing)), { CompletableFuture.completedFuture(Unit) })

        relay.run()

        val logged = logged()
        assertContains(logged, "java.sql.SQLException (SQL state 23505)")
        assertFalse(CUSTOMER_DATA in logged)
    }

    private fun logged(): String =
        appender.list.joinToString("\n") { event ->
            event.formattedMessage + event.throwableProxy?.let(ThrowableProxyUtil::asString).orEmpty()
        }

    private fun onePendingEvent(): MockDataProvider =
        MockDataProvider { execution ->
            val context = DSL.using(SQLDialect.POSTGRES)
            if ("pg_try_advisory_xact_lock" in execution.sql()) {
                val locked = DSL.field("locked", Boolean::class.javaObjectType)
                val result = context.newResult(locked)
                result.add(context.newRecord(locked).values(true))
                arrayOf(MockResult(1, result))
            } else {
                val record = context.newRecord(OUTBOX_EVENT)
                record.id = 1
                record.eventId = UUID(1, 1)
                record.aggregateId = UUID(0, 1)
                record.eventType = "order.paid.v1"
                record.payload = "{}"
                val result = context.newResult(OUTBOX_EVENT)
                result.add(record)
                arrayOf(MockResult(1, result))
            }
        }

    private fun database(provider: MockDataProvider): DataSource =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(DataSource::class.java)) { _, _, _ ->
            MockConnection(provider)
        } as DataSource
}
