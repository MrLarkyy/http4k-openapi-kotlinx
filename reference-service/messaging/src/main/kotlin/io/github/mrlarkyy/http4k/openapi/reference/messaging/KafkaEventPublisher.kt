package io.github.mrlarkyy.http4k.openapi.reference.messaging

import io.github.mrlarkyy.http4k.openapi.reference.persistence.PendingEvent
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringSerializer
import java.util.concurrent.Future

/**
 * Publishes to the Kafka [topic] with the aggregate id as record key, so the events of one aggregate share a
 * partition, and with the headers `event-id` and `event-type`.
 */
public class KafkaEventPublisher(
    bootstrapServers: String,
    private val topic: String,
) : EventPublisher,
    AutoCloseable {
    // The timeouts bound how long the outbox transaction stays open while Kafka does not answer.
    private val producer =
        KafkaProducer(
            mapOf<String, Any>(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to bootstrapServers,
                ProducerConfig.ACKS_CONFIG to "all",
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG to true,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG to 10_000,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG to 5_000,
                ProducerConfig.MAX_BLOCK_MS_CONFIG to 5_000,
            ),
            StringSerializer(),
            StringSerializer(),
        )

    override fun publish(event: PendingEvent): Future<*> {
        val record = ProducerRecord(topic, event.aggregateId.toString(), event.payload)
        record.headers().add("event-id", event.eventId.toString().encodeToByteArray())
        record.headers().add("event-type", event.eventType.encodeToByteArray())
        return producer.send(record)
    }

    override fun close() {
        producer.close()
    }
}
