package io.github.mrlarkyy.http4k.openapi.reference.container

import io.github.mrlarkyy.http4k.openapi.reference.messaging.CustomerSpendConsumer
import io.github.mrlarkyy.http4k.openapi.reference.persistence.CustomerSpendStore
import io.github.mrlarkyy.http4k.openapi.reference.persistence.DatabaseMigrator
import io.github.mrlarkyy.http4k.openapi.reference.persistence.DeadLetterStore
import org.jooq.SQLDialect
import org.jooq.exception.DataAccessException
import org.jooq.impl.DSL
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.sql.Connection
import java.sql.SQLException
import javax.sql.DataSource
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

private const val ORDER = "00000000-0000-0000-0000-0000000000b1"
private const val CUSTOMER = "00000000-0000-0000-0000-0000000000c1"

class ConsumerTest {
    private val database = PostgresTestDatabase.create().also { DatabaseMigrator(it).migrate() }
    private val context = DSL.using(database, SQLDialect.POSTGRES)
    private val topic = KafkaTestBroker.createTopic()

    @Test
    fun `redelivered events are counted once`() {
        send(paid(CUSTOMER, 1600))

        consumer("$topic-first").use { KafkaTestBroker.consume(it, 1) }
        // A group of its own reads the topic from the beginning again.
        consumer("$topic-second").use { KafkaTestBroker.consume(it, 1) }

        assertEquals(listOf("$CUSTOMER|1|1600"), totals())
    }

    @Test
    fun `an undecodable record is set aside and the next one is counted`() {
        send("{")
        send(paid(CUSTOMER, 1600))

        consumer(topic).use { KafkaTestBroker.consume(it, 2) }

        assertEquals(1L, deadLetters())
        assertEquals(listOf("$CUSTOMER|1|1600"), totals())
    }

    @Test
    fun `a total beyond the range of one amount keeps being counted`() {
        send(paid(CUSTOMER, Long.MAX_VALUE))
        send(paid(CUSTOMER, 1))

        consumer(topic).use { KafkaTestBroker.consume(it, 2) }

        assertEquals(listOf("$CUSTOMER|2|9223372036854775808"), totals())
    }

    @Test
    fun `records after a database failure are read again and counted once`() {
        send(paid(CUSTOMER, 100))
        send(paid(CUSTOMER, 20))
        send(paid(CUSTOMER, 3))
        var connections = 0
        val failingOnce =
            object : DataSource by database {
                override fun getConnection(): Connection {
                    if (++connections == 2) throw SQLException("The database is away")
                    return database.connection
                }
            }

        consumer(topic, failingOnce).use { consumer ->
            assertFailsWith<DataAccessException> { KafkaTestBroker.consume(consumer, 3) }
            KafkaTestBroker.consume(consumer, 2)
        }

        assertEquals(listOf("$CUSTOMER|3|123"), totals())
    }

    @Test
    fun `closing during a batch still finishes and commits it`() {
        send(paid(CUSTOMER, 1600))
        lateinit var consumer: CustomerSpendConsumer
        lateinit var closer: Thread
        val closingMeanwhile =
            object : DataSource by database {
                override fun getConnection(): Connection {
                    closer = thread { consumer.close() }
                    // close() waits for the batch only after it has woken the consumer.
                    while (closer.state != Thread.State.WAITING) Thread.onSpinWait()
                    return database.connection
                }
            }
        consumer = consumer(topic, closingMeanwhile)

        // The batch counts as processed only once its offsets are committed.
        consumer.use { KafkaTestBroker.consume(it, 1) }
        closer.join()
    }

    @Test
    fun `a failed consumption is logged without the message of the database`() {
        send(paid(CUSTOMER, 1600))
        val failing =
            object : DataSource by database {
                override fun getConnection(): Connection {
                    // Ends run() after the warning of this record.
                    Thread.currentThread().interrupt()
                    throw SQLException("Key (customer_id)=($CUSTOMER) already exists")
                }
            }
        val output = ByteArrayOutputStream()
        val standardOut = System.out

        consumer(topic, failing).use {
            System.setOut(PrintStream(output, true, Charsets.UTF_8))
            try {
                it.run()
            } finally {
                System.setOut(standardOut)
                Thread.interrupted()
            }
        }

        val logged = output.toString(Charsets.UTF_8)
        assertContains(logged, "java.sql.SQLException")
        assertFalse(CUSTOMER in logged)
    }

    // One key, so the records share a partition and keep their order.
    private fun send(payload: String) = KafkaTestBroker.send(topic, ORDER, "order.paid.v1", payload)

    private fun paid(
        customer: String,
        totalMinor: Long,
    ): String =
        """{"orderId":"$ORDER","customerId":"$customer","totalMinor":$totalMinor,""" +
            """"currency":"EUR","occurredAt":"2026-03-01T10:15:30Z"}"""

    private fun consumer(
        group: String,
        spendDatabase: DataSource = database,
    ): CustomerSpendConsumer =
        CustomerSpendConsumer(
            KafkaTestBroker.bootstrapServers,
            topic,
            group,
            CustomerSpendStore(spendDatabase),
            DeadLetterStore(database),
        )

    private fun totals(): List<String> =
        context
            .fetch("select customer_id || '|' || paid_orders || '|' || total_minor from customer_spend order by 1")
            .map { it[0].toString() }

    private fun deadLetters(): Long = context.fetchValue("select count(*) from dead_letter") as Long
}
