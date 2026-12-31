package io.github.mrlarkyy.http4k.openapi.reference.app

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.github.mrlarkyy.http4k.openapi.reference.api.referenceApi
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.CancelOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindPayment
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import io.github.mrlarkyy.http4k.openapi.reference.messaging.CustomerSpendConsumer
import io.github.mrlarkyy.http4k.openapi.reference.messaging.KafkaEventPublisher
import io.github.mrlarkyy.http4k.openapi.reference.messaging.OutboxRelay
import io.github.mrlarkyy.http4k.openapi.reference.persistence.CustomerSpendStore
import io.github.mrlarkyy.http4k.openapi.reference.persistence.DatabaseMigrator
import io.github.mrlarkyy.http4k.openapi.reference.persistence.DeadLetterStore
import io.github.mrlarkyy.http4k.openapi.reference.persistence.JooqTransactor
import io.github.mrlarkyy.http4k.openapi.reference.persistence.OutboxStore
import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.instrumentation.jdbc.datasource.JdbcTelemetry
import org.eclipse.jetty.server.ServerConnector
import org.http4k.server.Http4kServer
import org.http4k.server.Jetty
import org.http4k.server.asServer
import java.time.Clock
import java.time.Duration
import java.util.UUID
import javax.sql.DataSource
import kotlin.concurrent.thread

// Both are far below the time an idempotency key stays claimed, so no handler outlives its claim.
private val POOL_WAIT = Duration.ofSeconds(5)
private const val DATABASE_TIMEOUTS = "-c statement_timeout=10s -c lock_timeout=10s"

/**
 * The running order service: the HTTP API, the outbox relay and the consumer on one database and one Kafka topic.
 * Creating it migrates the database and starts all three; if that fails, what was started is closed again.
 *
 * [close] stops the HTTP server, the relay, the publisher, the consumer and the connection pool, in that order.
 * [openTelemetry] belongs to the caller, who closes it afterwards.
 */
public class ReferenceApplication(
    config: AppConfig,
    openTelemetry: OpenTelemetry,
) : AutoCloseable {
    private val shutdown = ShutdownSteps()
    private val server: Http4kServer =
        try {
            start(config, openTelemetry)
        } catch (e: Throwable) {
            shutdown.close()
            throw e
        }

    /** The port the HTTP server listens on. */
    public val port: Int = server.port()

    override fun close() {
        shutdown.close()
    }

    // Each part is added to the shutdown steps as soon as it exists, so they close in the reverse order.
    private fun start(
        config: AppConfig,
        openTelemetry: OpenTelemetry,
    ): Http4kServer {
        val pool = HikariDataSource(poolConfig(config))
        shutdown.add("connection pool", pool::close)
        DatabaseMigrator(pool).migrate()
        val traced = JdbcTelemetry.create(openTelemetry).wrap(pool)
        startConsumer(config, traced, openTelemetry)
        startRelay(config, pool, openTelemetry)
        return startServer(config, traced, openTelemetry)
    }

    private fun startConsumer(
        config: AppConfig,
        database: DataSource,
        openTelemetry: OpenTelemetry,
    ) {
        val consumer =
            CustomerSpendConsumer(
                config.kafkaBootstrapServers,
                config.kafkaTopic,
                config.kafkaGroup,
                CustomerSpendStore(database),
                DeadLetterStore(database),
                openTelemetry = openTelemetry,
            )
        val running = thread(name = "customer-spend-consumer", block = consumer::run)
        shutdown.add("consumer") {
            consumer.close()
            running.join()
        }
    }

    // The relay reads through the plain pool: traced, each of its polls would be a trace of its own.
    private fun startRelay(
        config: AppConfig,
        database: DataSource,
        openTelemetry: OpenTelemetry,
    ) {
        val publisher = KafkaEventPublisher(config.kafkaBootstrapServers, config.kafkaTopic, openTelemetry)
        shutdown.add("publisher", publisher::close)
        val relay = OutboxRelay(OutboxStore(database), publisher)
        val running = thread(name = "outbox-relay", block = relay::run)
        shutdown.add("outbox relay") {
            relay.close()
            running.join()
        }
    }

    private fun startServer(
        config: AppConfig,
        database: DataSource,
        openTelemetry: OpenTelemetry,
    ): Http4kServer {
        val transactor = JooqTransactor(database)
        val clock = Clock.systemUTC()
        val api =
            referenceApi(
                PlaceOrder(transactor, clock, UUID::randomUUID),
                FindOrder(transactor),
                CancelOrder(transactor, clock),
                PayOrder(transactor, clock, UUID::randomUUID),
                FindPayment(transactor),
                openTelemetry = openTelemetry,
            )
        val server =
            api.asServer(
                Jetty(config.httpPort, { jetty ->
                    ServerConnector(jetty).apply {
                        host = config.httpHost
                        port = config.httpPort
                    }
                }),
            )
        shutdown.add("HTTP server") { server.stop() }
        return server.start()
    }

    private fun poolConfig(config: AppConfig): HikariConfig =
        HikariConfig().apply {
            jdbcUrl = config.databaseUrl
            username = config.databaseUser
            password = config.databasePassword
            connectionTimeout = POOL_WAIT.toMillis()
            addDataSourceProperty("options", DATABASE_TIMEOUTS)
            // Error details quote row values, which must not reach logs or spans.
            addDataSourceProperty("logServerErrorDetail", "false")
        }
}
