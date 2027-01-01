package io.github.mrlarkyy.http4k.openapi.reference.messaging

import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.Context
import io.opentelemetry.context.propagation.TextMapGetter
import org.apache.kafka.common.header.Headers

private val TOPIC = AttributeKey.stringKey("messaging.destination.name")
private val PARTITION = AttributeKey.stringKey("messaging.destination.partition.id")
private val EVENT_TYPE = AttributeKey.stringKey("event.type")
private val ERROR_TYPE = AttributeKey.stringKey("error.type")

/**
 * The spans of one [topic], linked across Kafka by the `traceparent` header. Spans carry neither record keys nor
 * payloads, and of a failure only its class: messages can quote either.
 */
internal class KafkaTracing(
    openTelemetry: OpenTelemetry,
    private val topic: String,
) {
    private val tracer = openTelemetry.getTracer("io.github.mrlarkyy.http4k.openapi.reference.messaging")
    private val propagator = W3CTraceContextPropagator.getInstance()
    private val publishName = "publish $topic"
    private val processName = "process $topic"

    /** Starts the span of publishing one record and writes it into [headers]. The caller ends it. */
    fun startPublish(
        traceParent: String?,
        eventType: String,
        headers: Headers,
    ): Span {
        val stored = if (traceParent == null) emptyMap() else mapOf("traceparent" to traceParent)
        val span =
            tracer
                .spanBuilder(publishName)
                .setSpanKind(SpanKind.PRODUCER)
                // Never the current context: the relay thread publishes for many requests.
                .setParent(propagator.extract(Context.root(), stored, StoredGetter))
                .setAttribute(TOPIC, topic)
                .setAttribute(EVENT_TYPE, eventType)
                .startSpan()
        propagator.inject(Context.root().with(span), headers) { carrier, key, value ->
            carrier?.add(key, value.encodeToByteArray())
        }
        return span
    }

    fun published(
        span: Span,
        partition: Int,
    ) {
        span.setAttribute(PARTITION, partition.toString())
    }

    fun failed(
        span: Span,
        failure: Exception,
    ) {
        span.setStatus(StatusCode.ERROR)
        span.setAttribute(ERROR_TYPE, failure.javaClass.name)
    }

    /**
     * Runs [block] inside the span of processing one record. A missing or invalid `traceparent` in [headers] starts a
     * new trace. [eventType] must be `null` unless it is a known type, as the header is untrusted.
     */
    fun <T> process(
        headers: Headers,
        partition: Int,
        eventType: String?,
        block: () -> T,
    ): T {
        val builder =
            tracer
                .spanBuilder(processName)
                .setSpanKind(SpanKind.CONSUMER)
                .setParent(propagator.extract(Context.root(), headers, HeaderGetter))
                .setAttribute(TOPIC, topic)
                .setAttribute(PARTITION, partition.toString())
        if (eventType != null) builder.setAttribute(EVENT_TYPE, eventType)
        val span = builder.startSpan()
        try {
            return span.makeCurrent().use { block() }
        } catch (e: Exception) {
            failed(span, e)
            throw e
        } finally {
            span.end()
        }
    }

    // keys() is deprecated in the API but has no default, so a getter still has to implement it.
    private object StoredGetter : TextMapGetter<Map<String, String>> {
        @Suppress("OVERRIDE_DEPRECATION")
        override fun keys(carrier: Map<String, String>): Iterable<String> = carrier.keys

        override fun get(
            carrier: Map<String, String>?,
            key: String,
        ): String? = carrier?.get(key)
    }

    // Records can come from other producers. Only traceparent is read: a tracestate can hold anything, and it would
    // be exported with the span.
    private object HeaderGetter : TextMapGetter<Headers> {
        @Suppress("OVERRIDE_DEPRECATION")
        override fun keys(carrier: Headers): Iterable<String> = listOf("traceparent")

        override fun get(
            carrier: Headers?,
            key: String,
        ): String? =
            carrier
                ?.takeIf { key == "traceparent" }
                ?.lastHeader(key)
                ?.value()
                ?.decodeToString()
    }
}
