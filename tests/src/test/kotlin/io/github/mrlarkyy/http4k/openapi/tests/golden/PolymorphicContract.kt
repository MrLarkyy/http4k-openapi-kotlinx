package io.github.mrlarkyy.http4k.openapi.tests.golden

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import org.http4k.contract.ContractRoute
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.ConfigurableKotlinxSerialization

/**
 * One contract whose body has a nested sealed hierarchy with an object subclass, a hierarchy with its own
 * discriminator name and an open hierarchy registered in the serializers module.
 */
@OptIn(ExperimentalSerializationApi::class)
object PolymorphicContract {
    @Serializable
    sealed interface Shape

    @Serializable
    @SerialName("circle")
    data class Circle(
        val radius: Double,
        val unit: String = "cm",
    ) : Shape

    @Serializable
    sealed class Polygon : Shape

    @Serializable
    @SerialName("square")
    data class Square(
        val side: Int,
    ) : Polygon()

    @Serializable
    @SerialName("point")
    data object Point : Shape

    @Serializable
    @JsonClassDiscriminator("method")
    sealed class Payment

    @Serializable
    @SerialName("cash")
    data class Cash(
        val amount: Long,
    ) : Payment()

    interface Animal

    @Serializable
    @SerialName("dog")
    data class Dog(
        val name: String,
    ) : Animal

    @Serializable
    data class Drawing(
        val outline: Shape,
        val corner: Polygon,
        val dot: Shape?,
        val payment: Payment,
        val pet: Animal,
    )

    val format =
        ConfigurableKotlinxSerialization(
            json = {
                serializersModule =
                    SerializersModule {
                        polymorphic(Animal::class) { subclass(Dog::class, Dog.serializer()) }
                    }
            },
        )

    val drawing = Drawing(Circle(1.5, "mm"), Square(2), Point, Cash(5), Dog("Rex"))

    fun routes(): List<ContractRoute> {
        val lens = format.run { Body.auto<Drawing>().toLens() }
        val create =
            "/drawings" meta {
                summary = "Create a drawing"
                tags += RouteTags.of("drawings", "Drawing operations")
                description = "Stores a drawing."
                receiving(lens to drawing)
                returning(OK, lens to drawing)
            } bindContract POST to { _: Request -> Response(OK) }
        return listOf(create)
    }
}
