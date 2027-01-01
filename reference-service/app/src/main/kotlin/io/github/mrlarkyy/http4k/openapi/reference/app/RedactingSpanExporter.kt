package io.github.mrlarkyy.http4k.openapi.reference.app

import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.common.CompletableResultCode
import io.opentelemetry.sdk.trace.data.DelegatingSpanData
import io.opentelemetry.sdk.trace.data.EventData
import io.opentelemetry.sdk.trace.data.ExceptionEventData
import io.opentelemetry.sdk.trace.data.SpanData
import io.opentelemetry.sdk.trace.data.StatusData
import io.opentelemetry.sdk.trace.export.SpanExporter
import java.sql.SQLException

private val MESSAGE = AttributeKey.stringKey("exception.message")
private val STACK_TRACE = AttributeKey.stringKey("exception.stacktrace")
private val SQL_STATE = AttributeKey.stringKey("db.response.status_code")

/**
 * Passes spans on to [delegate] without exception messages, which can quote the values a request or a database row
 * holds. Exception events lose their message and stack trace, whose text repeats it, and statuses their description.
 * The exception type, the status code and the SQL state of a database failure remain.
 */
public class RedactingSpanExporter(
    private val delegate: SpanExporter,
) : SpanExporter {
    override fun export(spans: Collection<SpanData>): CompletableResultCode = delegate.export(spans.map(::Redacted))

    override fun flush(): CompletableResultCode = delegate.flush()

    override fun shutdown(): CompletableResultCode = delegate.shutdown()

    private class Redacted(
        span: SpanData,
    ) : DelegatingSpanData(span) {
        private val redactedEvents = span.events.map(::redact)
        private val redactedStatus = StatusData.create(span.status.statusCode, "")

        override fun getEvents(): List<EventData> = redactedEvents

        override fun getStatus(): StatusData = redactedStatus

        private fun redact(event: EventData): EventData {
            val attributes: Attributes =
                event.attributes
                    .toBuilder()
                    .remove(MESSAGE)
                    .remove(STACK_TRACE)
                    .apply {
                        val failure = (event as? ExceptionEventData)?.exception as? SQLException
                        failure?.sqlState?.let { put(SQL_STATE, it) }
                    }.build()
            return EventData.create(event.epochNanos, event.name, attributes, event.totalAttributeCount)
        }
    }
}
