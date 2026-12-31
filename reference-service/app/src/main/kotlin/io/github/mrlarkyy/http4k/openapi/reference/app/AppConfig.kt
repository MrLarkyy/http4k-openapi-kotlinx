package io.github.mrlarkyy.http4k.openapi.reference.app

import org.postgresql.Driver
import java.net.URLDecoder
import java.util.logging.Level
import java.util.logging.Logger

/** What the service needs to start. A plain class, so no `toString` can print the password. */
public class AppConfig(
    public val databaseUrl: String,
    public val databaseUser: String,
    public val databasePassword: String,
    public val kafkaBootstrapServers: String,
    public val kafkaTopic: String = "order-events",
    public val kafkaGroup: String = "reference-service",
    /** Loopback by default: the API has no authentication. */
    public val httpHost: String = "127.0.0.1",
    /** `0` picks a free port. */
    public val httpPort: Int = 8080,
) {
    public companion object {
        private const val MAX_PORT = 65535
        private val SERVER = Regex("""(\[[0-9A-Fa-f:.]+]|[A-Za-z0-9._-]+):(\d{1,5})""")
        private val KAFKA_NAME = Regex("""(?!\.{1,2}$)[A-Za-z0-9._-]{1,249}""")
        private val HOST = Regex("""[A-Za-z0-9._:-]+""")

        /**
         * Reads `DB_URL`, `DB_USER`, `DB_PASSWORD` and `KAFKA_BOOTSTRAP_SERVERS`, which are required, and
         * `KAFKA_TOPIC`, `KAFKA_GROUP`, `HTTP_HOST` and `HTTP_PORT`. A blank variable counts as not set.
         *
         * @throws IllegalArgumentException naming the variable, never its value, if one is missing or invalid
         */
        public fun fromEnvironment(environment: Map<String, String>): AppConfig {
            fun optional(name: String): String? = environment[name]?.takeIf { it.isNotBlank() }

            fun required(name: String): String = requireNotNull(optional(name)) { "Environment variable $name is not set" }

            fun valid(
                name: String,
                value: String,
                expected: String,
                isValid: (String) -> Boolean,
            ): String {
                require(isValid(value)) { "Environment variable $name must be $expected" }
                return value
            }

            val defaults = AppConfig("", "", "", "")
            return AppConfig(
                databaseUrl =
                    valid("DB_URL", required("DB_URL"), "a jdbc:postgresql: URL without credentials") {
                        isCredentialFreeUrl(it) && isParsableByDriver(it)
                    },
                databaseUser = required("DB_USER"),
                databasePassword = required("DB_PASSWORD"),
                kafkaBootstrapServers =
                    valid("KAFKA_BOOTSTRAP_SERVERS", required("KAFKA_BOOTSTRAP_SERVERS"), "a list of host:port") {
                        it.split(',').all(::isServer)
                    },
                kafkaTopic =
                    valid("KAFKA_TOPIC", optional("KAFKA_TOPIC") ?: defaults.kafkaTopic, "a Kafka topic name", KAFKA_NAME::matches),
                kafkaGroup = optional("KAFKA_GROUP") ?: defaults.kafkaGroup,
                httpHost = valid("HTTP_HOST", optional("HTTP_HOST") ?: defaults.httpHost, "a host name or address", HOST::matches),
                httpPort =
                    optional("HTTP_PORT")?.let { text ->
                        requireNotNull(text.toIntOrNull()?.takeIf { it in 0..MAX_PORT }) {
                            "Environment variable HTTP_PORT must be a port number from 0 to $MAX_PORT"
                        }
                    } ?: defaults.httpPort,
            )
        }

        // pgjdbc, the pool and the migrations quote the URL in messages and logs, so it must hold no secret.
        private fun isCredentialFreeUrl(url: String): Boolean {
            // Decoded, because pgjdbc decodes parts of the URL. A broken escape would make it quote the URL.
            val decoded =
                try {
                    URLDecoder.decode(url, Charsets.UTF_8)
                } catch (_: IllegalArgumentException) {
                    return false
                }
            // `user:secret@host` is not a form pgjdbc reads: it fails quoting all of it. `password=` covers sslpassword.
            return url.startsWith("jdbc:postgresql:") && '@' !in decoded && !decoded.contains("password=", ignoreCase = true)
        }

        // A URL the driver cannot parse is quoted in full by the pool that is given it, and by the driver while parsing:
        // its logger is off for the length of the check.
        private fun isParsableByDriver(url: String): Boolean {
            val logger = Logger.getLogger(Driver::class.java.name)
            val level = logger.level
            logger.level = Level.OFF
            return try {
                Driver().acceptsURL(url)
            } finally {
                logger.level = level
            }
        }

        private fun isServer(entry: String): Boolean {
            val match = SERVER.matchEntire(entry.trim()) ?: return false
            val port = match.groupValues[2].toInt()
            return port in 1..MAX_PORT
        }
    }
}
