package io.github.mrlarkyy.http4k.openapi.gradle

import kotlin.test.Test
import kotlin.test.assertEquals

class KotlinProjectTest {
    @Test
    fun `a Kotlin JVM project gets the schemas of its own serializable classes`() {
        val kotlin = requireNotNull(System.getProperty("h4oa.kotlin")) { "h4oa.kotlin is not set" }
        TestBuild().use { build ->
            build.write(
                "settings.gradle.kts",
                """
                pluginManagement { repositories { mavenCentral() } }
                rootProject.name = "sample"
                """.trimIndent(),
            )
            // The standard library comes with the sample classpath.
            build.write("gradle.properties", "kotlin.stdlib.default.dependency=false\n")
            build.write(
                "build.gradle.kts",
                """
                plugins {
                    kotlin("jvm") version "$kotlin"
                    kotlin("plugin.serialization") version "$kotlin"
                    id("io.github.mrlarkyy.http4k-openapi")
                }
                repositories { mavenCentral() }
                dependencies { implementation(files(${build.sampleClasspath("newest")})) }
                http4kOpenApi { contractProvider.set("ApiKt.api") }
                """.trimIndent(),
            )
            build.write("src/main/kotlin/Api.kt", API)

            build.build("generateOpenApi")

            assertEquals(setOf("Order"), build.keys("components", "schemas"))
        }
    }

    private companion object {
        val API =
            """
            import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
            import kotlinx.serialization.Serializable
            import org.http4k.contract.contract
            import org.http4k.contract.meta
            import org.http4k.contract.openapi.ApiInfo
            import org.http4k.contract.openapi.v3.OpenApi3
            import org.http4k.core.Body
            import org.http4k.core.HttpHandler
            import org.http4k.core.Method.GET
            import org.http4k.core.Request
            import org.http4k.core.Response
            import org.http4k.core.Status.Companion.OK
            import org.http4k.format.KotlinxSerialization
            import org.http4k.format.KotlinxSerialization.auto

            @Serializable
            data class Order(val id: String)

            fun api(): HttpHandler {
                val lens = Body.auto<Order>().toLens()
                return contract {
                    renderer =
                        OpenApi3(
                            ApiInfo("orders", "v1"),
                            KotlinxSerialization,
                            apiRenderer = KotlinxApiRenderer(KotlinxSerialization),
                        )
                    descriptionPath = "/openapi.json"
                    routes +=
                        "/orders" meta {
                            returning(OK, lens to Order("o-1"))
                        } bindContract GET to { _: Request -> Response(OK) }
                }
            }
            """.trimIndent()
    }
}
