package io.github.mrlarkyy.http4k.openapi.http4k

import kotlinx.serialization.json.JsonElement
import org.http4k.contract.jsonschema.JsonSchema
import org.openjdk.jmh.annotations.Benchmark
import org.openjdk.jmh.annotations.BenchmarkMode
import org.openjdk.jmh.annotations.Fork
import org.openjdk.jmh.annotations.Measurement
import org.openjdk.jmh.annotations.Mode
import org.openjdk.jmh.annotations.OutputTimeUnit
import org.openjdk.jmh.annotations.Scope
import org.openjdk.jmh.annotations.State
import org.openjdk.jmh.annotations.Warmup
import java.util.concurrent.TimeUnit

/** Schema and document generation for [ReferenceContract]: by a new renderer and by one that generated before. */
@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
// A new renderer's generation is still speeding up after five seconds.
@Warmup(iterations = 10, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public open class GenerationBenchmark {
    private val used = ReferenceContract.renderer()
    private val service = ReferenceContract.service()

    /** The first generation of a renderer, its construction included. */
    @Benchmark
    public open fun firstSchema(): JsonSchema<JsonElement> = ReferenceContract.schema(ReferenceContract.renderer())

    /** One more schema from a renderer that already walked the classes. */
    @Benchmark
    public open fun repeatedSchema(): JsonSchema<JsonElement> = ReferenceContract.schema(used)

    /** One more document of a served contract. */
    @Benchmark
    public open fun repeatedDocument(): String = ReferenceContract.document(service)
}
