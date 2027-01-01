package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.SerializersModuleCollector
import kotlinx.serialization.modules.overwriteWith
import kotlin.reflect.KClass

/**
 * The contextual serializers of [json], and a format in which each of them also accepts `null`. The constructor of a
 * class stores that null unchecked, so a default that calls a member of the value throws, and one that does not need the
 * value is accepted.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class NullableContextuals(
    private val json: Json,
) {
    private val providers = LinkedHashMap<KClass<*>, (List<KSerializer<*>>) -> KSerializer<*>>()

    init {
        json.serializersModule.dumpTo(Collector(providers))
    }

    /** The classes that have a contextual serializer. */
    val classes: Set<KClass<*>> get() = providers.keys

    /** Like [json], but with null for any contextual value. It can only decode, as writing such an object needs the value. */
    val format: Json by lazy {
        val replacements = SerializersModule { providers.forEach { (type, provider) -> contextual(type) { orNull(provider(it)) } } }
        Json(json) { serializersModule = json.serializersModule overwriteWith replacements }
    }

    @Suppress("UNCHECKED_CAST")
    private fun orNull(serializer: KSerializer<*>): KSerializer<*> = (serializer as KSerializer<Any>).nullable

    private class Collector(
        private val providers: MutableMap<KClass<*>, (List<KSerializer<*>>) -> KSerializer<*>>,
    ) : SerializersModuleCollector {
        override fun <T : Any> contextual(
            kClass: KClass<T>,
            provider: (typeArgumentsSerializers: List<KSerializer<*>>) -> KSerializer<*>,
        ) {
            providers[kClass] = provider
        }

        override fun <Base : Any, Sub : Base> polymorphic(
            baseClass: KClass<Base>,
            actualClass: KClass<Sub>,
            actualSerializer: KSerializer<Sub>,
        ) = Unit

        override fun <Base : Any> polymorphicDefaultSerializer(
            baseClass: KClass<Base>,
            defaultSerializerProvider: (value: Base) -> SerializationStrategy<Base>?,
        ) = Unit

        override fun <Base : Any> polymorphicDefaultDeserializer(
            baseClass: KClass<Base>,
            defaultDeserializerProvider: (className: String?) -> DeserializationStrategy<Base>?,
        ) = Unit
    }
}
