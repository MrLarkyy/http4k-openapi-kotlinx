package io.github.mrlarkyy.http4k.openapi.reference.container

import io.github.mrlarkyy.http4k.openapi.reference.app.AppConfig
import org.postgresql.ds.PGSimpleDataSource

/** The service on [database] and [topic] of the test containers, on a free port unless [httpPort] names one. */
internal fun applicationConfig(
    database: PGSimpleDataSource,
    topic: String,
    httpPort: Int = 0,
): AppConfig =
    AppConfig(
        // Not the URL of the data source, which carries the password.
        databaseUrl =
            "jdbc:postgresql://${database.serverNames[0]}:${database.portNumbers[0]}/${database.databaseName}",
        databaseUser = checkNotNull(database.user) { "The data source names no user" },
        databasePassword = checkNotNull(database.password) { "The data source has no password" },
        kafkaBootstrapServers = KafkaTestBroker.bootstrapServers,
        kafkaTopic = topic,
        kafkaGroup = topic,
        httpPort = httpPort,
    )
