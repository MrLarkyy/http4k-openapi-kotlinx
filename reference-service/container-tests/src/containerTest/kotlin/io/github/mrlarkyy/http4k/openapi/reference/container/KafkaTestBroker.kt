package io.github.mrlarkyy.http4k.openapi.reference.container

import io.github.mrlarkyy.http4k.openapi.reference.messaging.CustomerSpendConsumer
import org.apache.kafka.clients.admin.Admin
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.testcontainers.kafka.KafkaContainer
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

private const val PARTITIONS = 3
private val TIMEOUT = Duration.ofSeconds(30)
private val POLL = Duration.ofMillis(200)

/** One Kafka container per test JVM, with a topic of its own for every test. Testcontainers removes it. */
internal object KafkaTestBroker {
    private val container by lazy { KafkaContainer("apache/kafka:4.4.0").apply { start() } }
    private val topics = AtomicInteger()

    val bootstrapServers: String get() = container.bootstrapServers

    fun createTopic(): String {
        val name = "events_${topics.incrementAndGet()}"
        Admin.create(mapOf<String, Any>("bootstrap.servers" to bootstrapServers)).use {
            it.createTopics(listOf(NewTopic(name, PARTITIONS, 1.toShort()))).all().get()
        }
        return name
    }

    /** Puts one record on [topic] the way the relay does, with any [payload]. */
    fun send(
        topic: String,
        key: String,
        eventType: String,
        payload: String,
        traceParent: String? = null,
    ) {
        val record = ProducerRecord(topic, key, payload)
        record.headers().add("event-id", UUID.randomUUID().toString().encodeToByteArray())
        record.headers().add("event-type", eventType.encodeToByteArray())
        if (traceParent != null) record.headers().add("traceparent", traceParent.encodeToByteArray())
        val config = mapOf<String, Any>(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to bootstrapServers)
        KafkaProducer(config, StringSerializer(), StringSerializer()).use { it.send(record).get() }
    }

    /** Waits for [count] records of [topic]; those of one partition keep their order. */
    fun read(
        topic: String,
        count: Int,
    ): List<ConsumerRecord<String, String>> {
        val config = mapOf<String, Any>(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to bootstrapServers)
        KafkaConsumer(config, StringDeserializer(), StringDeserializer()).use { consumer ->
            val partitions = (0 until PARTITIONS).map { TopicPartition(topic, it) }
            consumer.assign(partitions)
            consumer.seekToBeginning(partitions)
            val records = mutableListOf<ConsumerRecord<String, String>>()
            val deadline = System.nanoTime() + TIMEOUT.toNanos()
            while (records.size < count) {
                check(System.nanoTime() < deadline) { "Read ${records.size} of $count records of $topic" }
                consumer.poll(POLL).forEach { records += it }
            }
            return records
        }
    }

    /** Polls [consumer] until it has processed [count] records. */
    fun consume(
        consumer: CustomerSpendConsumer,
        count: Int,
    ) {
        var processed = 0
        val deadline = System.nanoTime() + TIMEOUT.toNanos()
        while (processed < count) {
            check(System.nanoTime() < deadline) { "Consumed $processed of $count records" }
            processed += consumer.pollOnce(POLL)
        }
    }
}
