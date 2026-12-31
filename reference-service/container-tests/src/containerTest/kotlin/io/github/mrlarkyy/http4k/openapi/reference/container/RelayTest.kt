package io.github.mrlarkyy.http4k.openapi.reference.container

import io.github.mrlarkyy.http4k.openapi.reference.domain.order.CustomerId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.Money
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderId
import io.github.mrlarkyy.http4k.openapi.reference.domain.order.OrderLine
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import io.github.mrlarkyy.http4k.openapi.reference.messaging.CustomerSpendConsumer
import io.github.mrlarkyy.http4k.openapi.reference.messaging.EventPublisher
import io.github.mrlarkyy.http4k.openapi.reference.messaging.KafkaEventPublisher
import io.github.mrlarkyy.http4k.openapi.reference.messaging.OutboxRelay
import io.github.mrlarkyy.http4k.openapi.reference.persistence.CustomerSpendStore
import io.github.mrlarkyy.http4k.openapi.reference.persistence.DatabaseMigrator
import io.github.mrlarkyy.http4k.openapi.reference.persistence.DeadLetterStore
import io.github.mrlarkyy.http4k.openapi.reference.persistence.JooqTransactor
import io.github.mrlarkyy.http4k.openapi.reference.persistence.OutboxStore
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.jooq.SQLDialect
import org.jooq.impl.DSL
import java.time.Clock
import java.util.Currency
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val CUSTOMER = CustomerId(UUID.fromString("00000000-0000-0000-0000-0000000000c1"))
private val LINES = listOf(OrderLine("tea", 2, Money(800, Currency.getInstance("EUR"))))

private class Crash : Error()

class RelayTest {
    private val database = PostgresTestDatabase.create().also { DatabaseMigrator(it).migrate() }
    private val transactor = JooqTransactor(database)
    private val store = OutboxStore(database)
    private val topic = KafkaTestBroker.createTopic()

    @Test
    fun `the events of an order arrive in order and are not published again`() {
        val id = paidOrder()

        KafkaEventPublisher(KafkaTestBroker.bootstrapServers, topic).use { publisher ->
            val relay = OutboxRelay(store, publisher)
            assertEquals(3, relay.publishBatch())
            assertEquals(0, relay.publishBatch())
        }

        val records = KafkaTestBroker.read(topic, 3)
        assertEquals(List(3) { id.value.toString() }, records.map { it.key() })
        assertEquals(
            listOf("order.placed.v1", "order.paid.v1", "payment.captured.v1"),
            records.map { it.header("event-type") },
        )
    }

    @Test
    fun `an event with an invalid stored trace parent is still published`() {
        paidOrder()
        DSL.using(database, SQLDialect.POSTGRES).execute("update outbox_event set trace_parent = '00-not-a-trace-01'")

        KafkaEventPublisher(KafkaTestBroker.bootstrapServers, topic).use { publisher ->
            assertEquals(3, OutboxRelay(store, publisher).publishBatch())
        }
    }

    @Test
    fun `a second relay publishes nothing while the first holds the batch`() {
        paidOrder()
        var sentBySecond = 0
        val second =
            OutboxRelay(store, {
                sentBySecond++
                CompletableFuture.completedFuture(Unit)
            })
        val publishedBySecond = mutableSetOf<Int>()
        val first =
            OutboxRelay(store, {
                publishedBySecond += second.publishBatch()
                CompletableFuture.completedFuture(Unit)
            })

        first.publishBatch()

        assertEquals(setOf(0), publishedBySecond)
        assertEquals(0, sentBySecond)
    }

    @Test
    fun `a relay restart mid-batch loses no event and none is counted twice`() {
        paidOrder()

        KafkaEventPublisher(KafkaTestBroker.bootstrapServers, topic).use { publisher ->
            var sent = 0
            val crashing =
                EventPublisher { event ->
                    val future = publisher.publish(event)
                    future.get()
                    if (++sent == 2) throw Crash()
                    future
                }
            assertFailsWith<Crash> { OutboxRelay(store, crashing).publishBatch() }
            assertEquals(3, OutboxRelay(store, publisher).publishBatch())
        }
        CustomerSpendConsumer(
            KafkaTestBroker.bootstrapServers,
            topic,
            topic,
            CustomerSpendStore(database),
            DeadLetterStore(database),
        ).use { KafkaTestBroker.consume(it, 5) }

        val context = DSL.using(database, SQLDialect.POSTGRES)
        val stored = context.fetch("select event_id from outbox_event").map { it[0].toString() }
        assertEquals(stored.toSet(), KafkaTestBroker.read(topic, 5).map { it.header("event-id") }.toSet())
        assertEquals(
            "1|1600",
            context.fetchValue("select paid_orders || '|' || total_minor from customer_spend").toString(),
        )
    }

    private fun paidOrder(): OrderId {
        val id = PlaceOrder(transactor, Clock.systemUTC(), UUID::randomUUID)(CUSTOMER, LINES).id
        PayOrder(transactor, Clock.systemUTC(), UUID::randomUUID)(id)
        return id
    }

    private fun ConsumerRecord<String, String>.header(name: String): String = headers().lastHeader(name).value().decodeToString()
}
