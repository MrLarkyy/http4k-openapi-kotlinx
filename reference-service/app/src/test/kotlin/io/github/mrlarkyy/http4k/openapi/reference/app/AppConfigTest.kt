package io.github.mrlarkyy.http4k.openapi.reference.app

import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppConfigTest {
    private val required =
        mapOf(
            "DB_URL" to "jdbc:postgresql://127.0.0.1:5432/orders",
            "DB_USER" to "orders",
            "DB_PASSWORD" to "secret",
            "KAFKA_BOOTSTRAP_SERVERS" to "localhost:9092",
        )

    @Test
    fun `an environment with only the required variables listens on loopback`() {
        val config = AppConfig.fromEnvironment(required)

        assertEquals("127.0.0.1", config.httpHost)
    }

    @Test
    fun `a missing or invalid variable is named without its value`() {
        val environments =
            listOf(
                required - "DB_PASSWORD",
                required + ("DB_USER" to " "),
                required + ("DB_URL" to "jdbc:postgresql://db/orders?password=secret"),
                required + ("KAFKA_BOOTSTRAP_SERVERS" to "localhost:9092,secret"),
                required + ("KAFKA_TOPIC" to "secret topic"),
                required + ("HTTP_HOST" to "secret host"),
                required + ("HTTP_PORT" to "65536"),
            )

        val messages =
            environments.map { assertFailsWith<IllegalArgumentException> { AppConfig.fromEnvironment(it) }.message }

        assertEquals(
            listOf(
                "Environment variable DB_PASSWORD is not set",
                "Environment variable DB_USER is not set",
                "Environment variable DB_URL must be a jdbc:postgresql: URL without credentials",
                "Environment variable KAFKA_BOOTSTRAP_SERVERS must be a list of host:port",
                "Environment variable KAFKA_TOPIC must be a Kafka topic name",
                "Environment variable HTTP_HOST must be a host name or address",
                "Environment variable HTTP_PORT must be a port number from 0 to 65535",
            ),
            messages,
        )
    }

    @Test
    fun `a database URL with credentials in any form is refused without quoting it`() {
        val urls =
            listOf(
                "jdbc:postgresql://orders:secret@db/orders",
                "jdbc:postgresql://orders:se/cret@db/orders",
                "jdbc:postgresql://orders:secret%40db/orders",
                "jdbc:postgresql://db/orders?sslpassword=secret",
                "jdbc:postgresql://db/orders?pass%77ord=secret",
                "jdbc:postgresql://db/orders?token=secret%",
            )

        val messages =
            urls.map { url ->
                assertFailsWith<IllegalArgumentException> { AppConfig.fromEnvironment(required + ("DB_URL" to url)) }.message
            }

        assertEquals(List(urls.size) { "Environment variable DB_URL must be a jdbc:postgresql: URL without credentials" }, messages)
    }

    @Test
    fun `a database URL the driver cannot parse is refused without quoting or logging it`() {
        val urls = listOf("jdbc:postgresql://db.example", "jdbc:postgresql://db.example:54x2/ordersdb")

        val (messages, logged) =
            recordingDriverLog {
                urls.map { url ->
                    assertFailsWith<IllegalArgumentException> { AppConfig.fromEnvironment(required + ("DB_URL" to url)) }.message
                }
            }

        assertEquals(List(urls.size) { "Environment variable DB_URL must be a jdbc:postgresql: URL without credentials" }, messages)
        assertEquals(emptyList(), logged.filter { "db.example" in it })
    }

    // pgjdbc logs through java.util.logging; a record holds the URL in its parameters, not in its message.
    private fun <T> recordingDriverLog(block: () -> T): Pair<T, List<String>> {
        val logged = mutableListOf<String>()
        val handler =
            object : Handler() {
                override fun publish(record: LogRecord) {
                    logged += "${record.message} ${record.parameters.orEmpty().joinToString()}"
                }

                override fun flush() = Unit

                override fun close() = Unit
            }
        val logger = Logger.getLogger("org.postgresql")
        logger.addHandler(handler)
        return try {
            block() to logged
        } finally {
            logger.removeHandler(handler)
        }
    }
}
