package io.github.mrlarkyy.http4k.openapi.tests.golden

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.http4k.contract.ContractRoute
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import org.http4k.format.ConfigurableKotlinxSerialization

/**
 * One contract with every primitive kind, nullable primitives, enums and references, and properties with defaults.
 * The format writes explicit nulls, so the request body shows that the schemas accept them.
 */
object KindsContract {
    @Serializable
    enum class Color {
        @SerialName("red")
        RED,

        @SerialName("dark-blue")
        DARK_BLUE,
    }

    @Serializable
    data class Owner(
        val name: String,
    )

    @Serializable
    data class Kinds(
        val byte: Byte,
        val short: Short,
        val int: Int,
        val long: Long,
        val float: Float,
        val double: Double,
        val boolean: Boolean,
        val char: Char,
        val string: String,
        val color: Color,
        @SerialName("renamed_property")
        val renamed: String,
        val maybeInt: Int?,
        val maybeString: String?,
        val maybeColor: Color?,
        val maybeOwner: Owner?,
        val owner: Owner,
        val defaultInt: Int = 7,
        val defaultLong: Long = 8_000_000_000L,
        val defaultDouble: Double = 0.5,
        val defaultBoolean: Boolean = true,
        val defaultString: String = "x",
        val defaultColor: Color = Color.DARK_BLUE,
        val defaultMaybe: String? = null,
        val defaultList: List<Int> = listOf(1, 2),
    )

    val format = ConfigurableKotlinxSerialization(json = {})

    private val lens = format.run { Body.auto<Kinds>().toLens() }

    val filled =
        Kinds(
            byte = 1,
            short = 2,
            int = 3,
            long = 4_000_000_000L,
            float = 1.5f,
            double = 2.5,
            boolean = false,
            char = 'c',
            string = "s",
            color = Color.RED,
            renamed = "r",
            maybeInt = 5,
            maybeString = "m",
            maybeColor = Color.DARK_BLUE,
            maybeOwner = Owner("Ada"),
            owner = Owner("Bob"),
        )

    val empty = filled.copy(maybeInt = null, maybeString = null, maybeColor = null, maybeOwner = null)

    /** The body that the lens of the contract writes for [kinds]. */
    fun encode(kinds: Kinds): String = Response(OK).with(lens of kinds).bodyString()

    fun routes(): List<ContractRoute> {
        val create =
            "/kinds" meta {
                summary = "Create kinds"
                tags += RouteTags.of("kinds", "Kind operations")
                description = "Stores every kind."
                receiving(lens to empty)
                returning(OK, lens to filled)
            } bindContract POST to { _: Request -> Response(OK) }
        return listOf(create)
    }
}
