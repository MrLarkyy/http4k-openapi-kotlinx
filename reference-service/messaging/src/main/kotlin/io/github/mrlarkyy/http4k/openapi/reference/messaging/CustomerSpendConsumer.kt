package io.github.mrlarkyy.http4k.openapi.reference.messaging

import io.github.mrlarkyy.http4k.openapi.reference.persistence.CustomerSpendStore
import io.github.mrlarkyy.http4k.openapi.reference.persistence.DeadLetterStore
import io.github.mrlarkyy.http4k.openapi.reference.persistence.event.EventCodec
import io.opentelemetry.api.OpenTelemetry
import org.apache.kafka.clients.consumer.CommitFailedException
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.ConsumerRecords
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.consumer.OffsetAndMetadata
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.errors.WakeupException
import org.apache.kafka.common.serialization.ByteArrayDeserializer
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private val IGNORED_TYPES = setOf(EventCodec.ORDER_PLACED, EventCodec.ORDER_CANCELLED, EventCodec.PAYMENT_CAPTURED)

/**
 * Adds the paid orders published on [topic] to what each customer spent. An event counts once per [consumerName],
 * however often it is delivered. A record that can never be processed goes to [deadLetters].
 *
 * The offsets of a record are committed only after its effect is stored.
 *
 * Each record of a type that is not ignored is processed in a consumer span of [openTelemetry], a child of the
 * record's `traceparent` header if that is valid.
 */
public class CustomerSpendConsumer(
    bootstrapServers: String,
    private val topic: String,
    groupId: String,
    private val spend: CustomerSpendStore,
    private val deadLetters: DeadLetterStore,
    private val consumerName: String = "customer-spend",
    private val pause: Duration = Duration.ofSeconds(1),
    openTelemetry: OpenTelemetry = OpenTelemetry.noop(),
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(CustomerSpendConsumer::class.java)
    private val tracing = KafkaTracing(openTelemetry, topic)
    private val closed = CountDownLatch(1)

    // A Kafka consumer must not be used by two threads at once; only wakeup() is exempt.
    private val inUse = ReentrantLock()
    private val consumer =
        KafkaConsumer(
            mapOf<String, Any>(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG to groupId,
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG to false,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
                ConsumerConfig.MAX_POLL_RECORDS_CONFIG to 100,
            ),
            ByteArrayDeserializer(),
            ByteArrayDeserializer(),
        ).apply { subscribe(listOf(topic)) }

    /**
     * Waits up to [timeout] for records, processes them and returns how many were processed, zero after [close].
     *
     * If a record cannot be stored, the ones before it are committed, it and the ones after it are read again by
     * the next call, and the failure is thrown.
     */
    public fun pollOnce(timeout: Duration): Int =
        inUse.withLock {
            if (closed.count == 0L) return 0
            try {
                process(consumer.poll(timeout))
            } catch (_: WakeupException) {
                0
            }
        }

    /** Processes records until [close], retrying after a pause when that fails. */
    public fun run() {
        while (closed.count > 0) {
            try {
                pollOnce(pause)
            } catch (e: Exception) {
                log.warn("Consuming from {} failed, retrying after a pause: {}", topic, failureTrace(e))
                if (awaitClose()) return
            }
        }
    }

    /** Stops [run] and leaves the consumer group after the current batch. Safe to call from any thread. */
    override fun close() {
        if (closed.count == 0L) return
        closed.countDown()
        consumer.wakeup()
        inUse.withLock { consumer.close() }
    }

    private fun process(records: ConsumerRecords<ByteArray?, ByteArray?>): Int {
        val processed = mutableMapOf<TopicPartition, OffsetAndMetadata>()
        try {
            for (record in records) {
                handle(record)
                processed[TopicPartition(record.topic(), record.partition())] = OffsetAndMetadata(record.offset() + 1)
            }
        } catch (e: Exception) {
            for (partition in records.partitions()) {
                val next = processed[partition]?.offset() ?: records.records(partition).first().offset()
                consumer.seek(partition, next)
            }
            try {
                commit(processed)
            } catch (commitFailure: Exception) {
                e.addSuppressed(commitFailure)
            }
            throw e
        }
        commit(processed)
        return records.count()
    }

    private fun commit(offsets: Map<TopicPartition, OffsetAndMetadata>) {
        if (offsets.isEmpty()) return
        try {
            try {
                consumer.commitSync(offsets)
            } catch (_: WakeupException) {
                // close() woke the consumer during the batch. A wakeup is raised only once.
                consumer.commitSync(offsets)
            }
        } catch (e: CommitFailedException) {
            // The partitions moved to another consumer, which reads the records again and skips the counted ones.
            log.warn("Offsets of {} were not committed: {}", offsets.keys, failureTrace(e))
        }
    }

    private fun handle(record: ConsumerRecord<ByteArray?, ByteArray?>) {
        val type = record.header("event-type")
        if (type in IGNORED_TYPES) return
        tracing.process(record.headers(), record.partition(), type?.takeIf { it == EventCodec.ORDER_PAID }) {
            apply(record, type)
        }
    }

    private fun apply(
        record: ConsumerRecord<ByteArray?, ByteArray?>,
        type: String?,
    ) {
        if (type != EventCodec.ORDER_PAID) return setAside(record, "header event-type is missing or unknown")
        val eventId =
            record.header("event-id")?.let(::uuidOrNull)
                ?: return setAside(record, "header event-id is missing or not a UUID")
        val payload = record.value() ?: return setAside(record, "the record has no value")
        val paid =
            try {
                EventCodec.decodeOrderPaid(payload.decodeToString())
            } catch (e: IllegalArgumentException) {
                // The message of the failure quotes the payload, so only its kind is kept.
                return setAside(record, "payload of $type cannot be read: ${e.javaClass.simpleName}")
            }
        spend.addPaidOrder(consumerName, eventId, paid.customerId, paid.total)
    }

    private fun setAside(
        record: ConsumerRecord<ByteArray?, ByteArray?>,
        reason: String,
    ) {
        deadLetters.add(record.topic(), record.partition(), record.offset(), record.key(), record.value(), reason)
        log.warn("Record {} of {}-{} was set aside: {}", record.offset(), record.topic(), record.partition(), reason)
    }

    private fun ConsumerRecord<ByteArray?, ByteArray?>.header(name: String): String? = headers().lastHeader(name)?.value()?.decodeToString()

    private fun uuidOrNull(text: String): UUID? =
        try {
            UUID.fromString(text)
        } catch (_: IllegalArgumentException) {
            null
        }

    // True when the consumer should stop: it was closed or its thread interrupted.
    private fun awaitClose(): Boolean =
        try {
            closed.await(pause.toMillis(), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            true
        }
}
