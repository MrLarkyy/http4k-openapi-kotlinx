package io.github.mrlarkyy.http4k.openapi.reference.app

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
                "Environment variable DB_URL must be of the form jdbc:postgresql://host[:port]/database[?sslmode=mode]",
                "Environment variable KAFKA_BOOTSTRAP_SERVERS must be a list of host:port",
                "Environment variable KAFKA_TOPIC must be a Kafka topic name",
                "Environment variable HTTP_HOST must be a host name or address",
                "Environment variable HTTP_PORT must be a port number from 0 to 65535",
            ),
            messages,
        )
    }

    @Test
    fun `a plain database URL is accepted`() {
        val urls =
            listOf(
                "jdbc:postgresql://127.0.0.1:5432/orders",
                "jdbc:postgresql://db.example/orders",
                "jdbc:postgresql://[::1]:5432/orders_db",
                "jdbc:postgresql://db:65535/orders?sslmode=verify-full",
            )

        assertEquals(urls, urls.map { AppConfig.fromEnvironment(required + ("DB_URL" to it)).databaseUrl })
    }

    @Test
    fun `a refused database URL appears in no output or exception`() {
        val urls =
            listOf(
                "jdbc:postgresql://orders:s3cret-marker/ordersdb",
                "jdbc:postgresql://s3cret-marker",
                "jdbc:postgresql:s3cret-marker",
                "jdbc:postgresql:///s3cret-marker",
                "orders:s3cret-marker@db/orders",
                "postgresql://orders:s3cret-marker@db/orders",
                "jdbc:postgresql://orders:s3cret-marker@db/orders",
                "jdbc:postgresql://orders:s3cret/-marker@db/orders",
                "jdbc:postgresql://orders:s3cret-marker%40db/orders",
                "jdbc:postgresql://db/orders?password=s3cret-marker",
                "jdbc:postgresql://db/orders?sslpassword=s3cret-marker",
                "jdbc:postgresql://db/orders?pass%77ord=s3cret-marker",
                "jdbc:postgresql://db/orders?token=s3cret-marker%",
                "jdbc:postgresql://db/orders?sslmode=s3cret-marker",
                "jdbc:postgresql://db/orders?s3cret-marker",
                "jdbc:postgresql://db:0/s3cret-marker",
                "jdbc:postgresql://db:65536/s3cret-marker",
                "jdbc:postgresql://db/orders s3cret-marker",
                " jdbc:postgresql://db/s3cret-marker",
                "jdbc:postgresql://db/s3cret-marker\n",
            )

        val (failures, output) =
            capturingOutput {
                urls.map { url ->
                    assertFailsWith<IllegalArgumentException> { AppConfig.fromEnvironment(required + ("DB_URL" to url)) }
                }
            }

        val expected = "Environment variable DB_URL must be of the form jdbc:postgresql://host[:port]/database[?sslmode=mode]"
        assertEquals(List(urls.size) { expected }, failures.map { it.message })
        assertEquals("", output)
        val exceptions = failures.joinToString("\n") { it.stackTraceToString() }
        assertEquals(emptyList(), (urls + "s3cret-marker").filter { it in exceptions })
    }
}
