package io.github.mrlarkyy.http4k.openapi.reference.stack

import java.net.URI

/** Where `reference-service/compose.yaml` publishes the stack, and its throwaway database credentials. */
internal object StackAddresses {
    val service: URI = URI.create("http://127.0.0.1:8080")

    // Grafana of grafana/otel-lgtm allows anonymous access and provisions its Tempo data source with the uid `tempo`.
    const val TRACES: String = "http://127.0.0.1:3000/api/datasources/proxy/uid/tempo/api/traces"

    const val DATABASE_URL: String = "jdbc:postgresql://127.0.0.1:15432/reference"
    const val DATABASE_USER: String = "reference"
    const val DATABASE_PASSWORD: String = "reference"
}
