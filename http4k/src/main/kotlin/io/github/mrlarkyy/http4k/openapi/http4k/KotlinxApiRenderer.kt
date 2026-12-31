package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.DefaultValues
import io.github.mrlarkyy.http4k.openapi.http4k.internal.DefinitionRegistry
import io.github.mrlarkyy.http4k.openapi.http4k.internal.DescriptorWalker
import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaFactory
import io.github.mrlarkyy.http4k.openapi.http4k.internal.SchemaForm
import io.github.mrlarkyy.http4k.openapi.http4k.internal.SchemaModel
import io.github.mrlarkyy.http4k.openapi.http4k.internal.SchemaNames
import io.github.mrlarkyy.http4k.openapi.http4k.internal.WalkedSchema
import io.github.mrlarkyy.http4k.openapi.http4k.internal.renamed
import io.github.mrlarkyy.http4k.openapi.http4k.internal.schemaRef
import io.github.mrlarkyy.http4k.openapi.http4k.internal.toJson
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.ClassDiscriminatorMode
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializerOrNull
import org.http4k.contract.jsonschema.JsonSchema
import org.http4k.contract.openapi.ApiRenderer
import org.http4k.contract.openapi.v3.Api
import org.http4k.contract.openapi.v3.OpenApi3ApiRenderer
import org.http4k.format.ConfigurableKotlinxSerialization
import org.http4k.format.KotlinxSerialization
import java.util.concurrent.ConcurrentHashMap

/**
 * An http4k [ApiRenderer] that builds the schemas of `@Serializable` request and response examples from their
 * kotlinx.serialization descriptors and puts them into `components/schemas`.
 *
 * ```
 * val renderer = OpenApi3(apiInfo, KotlinxSerialization, apiRenderer = KotlinxApiRenderer(KotlinxSerialization))
 * ```
 *
 * http4k asks for a schema of the example of each body, so a body needs an example, for instance
 * `receiving(lens to Item("a"))`. A schema is named after the serial name of the type without its package, so
 * `@SerialName("shop.Item")` gives `Item`; the same type in several routes gives one schema. When two different
 * schemas would get one name and at least one of them was built by this renderer (also when the other one was rendered
 * by http4k), rendering fails with an [IllegalStateException] instead of one schema silently overwriting the other.
 * Two different schemas that were both rendered by http4k keep http4k's behaviour: the last one wins.
 *
 * Supported for now: classes and objects whose properties are primitives, enums (listed by serial name), further such
 * classes, sealed and open polymorphic types, lists, sets and maps of these, each nullable or not. A list or set is an
 * `array` with `items`, a map an `object` with `additionalProperties`; map keys are primitives or enums. A recursive
 * type refers to its own schema. [SchemaLimits] bound the nesting and the number of schemas. A polymorphic type is a `oneOf` with a
 * `discriminator` and its `mapping`; each subclass appears as the schema `<Base>_<Subclass>`, which adds the
 * discriminator property to the subclass schema. The discriminator is named by `JsonClassDiscriminator`, else by the
 * `classDiscriminator` of the [json]; open subclasses are the ones registered in its serializers module. A property is `required` unless it has a default, or is nullable while the [json]
 * has `explicitNulls` off. A nullable property is written with `nullable` in OpenAPI 3.0 and with a `null` type from
 * 3.1 on.
 *
 * Default values come from the example, whatever `encodeDefaults` says: it is encoded, decoded again without the
 * optional properties of one object, and the values that the constructor filled in are written as `default`. This runs
 * the constructors and serializers of your classes. A property gets no `default` (and stays optional) when its class
 * does not occur in any example, when decoding fails, when the value is longer than 4096 characters of JSON, or when it
 * differs between two decodings, such as a random number, the clock or a copy of another property, or differs between
 * two classes that share one schema. A default read from
 * the environment or the current date ends up in the document as it was at that moment.
 *
 * Everything else fails with an [IllegalArgumentException] that names
 * the path to the property: maps with other keys, `JsonElement` types, value classes (as
 * property, item or example) and contextual serializers. So do a polymorphic type without registered subclasses, with a
 * subclass that is no class or object or has a property named like the discriminator, or with `useArrayPolymorphism`
 * or `classDiscriminatorMode = NONE`. A [json] with a naming strategy or `classDiscriminatorMode = ALL_JSON_OBJECTS`
 * is rejected too.
 *
 * Examples that this renderer cannot read a descriptor from, such as JSON elements, strings, numbers, generic classes
 * or types without a class or object descriptor, are rendered by http4k's [OpenApi3ApiRenderer] as without this
 * renderer, which also covers the probe that http4k renders first. The example of a subtype of a sealed or open
 * hierarchy is rendered as that concrete class, without a discriminator.
 *
 * Use one instance per contract: an instance owns its name registry and descriptor cache (bounded by
 * [SchemaLimits]), which are what detect name collisions, and it is safe for concurrent use.
 *
 * @param json the http4k kotlinx.serialization format of the contract; its serializers module finds the serializers.
 * @param limits how large the schemas may get; the constructor without it uses the default [SchemaLimits].
 */
@OptIn(ExperimentalSerializationApi::class)
public class KotlinxApiRenderer
    public constructor(
        private val json: ConfigurableKotlinxSerialization,
        limits: SchemaLimits,
    ) : ApiRenderer<Api<JsonElement>, JsonElement> {
        /** A renderer for the schemas of [json] with the default [SchemaLimits]. */
        @JvmOverloads
        public constructor(json: ConfigurableKotlinxSerialization = KotlinxSerialization) : this(json, SchemaLimits())

        private val openApi3 = OpenApi3ApiRenderer(json)
        private val walker = DescriptorWalker(json.json, limits.maxDepth, limits.maxDefinitions)
        private val registry = DefinitionRegistry(limits.maxDefinitions)
        private val defaultValues = DefaultValues(json.json, limits.maxDepth)
        private val factory = JsonSchemaFactory.resolve()
        private val walked = ConcurrentHashMap<Class<*>, WalkedSchema>()

        // The document names whose defaults the examples of a class have told. Every class is asked, because classes
        // with one schema name may have different defaults.
        private val probed = ConcurrentHashMap<Class<*>, MutableSet<String>>()

        init {
            require(json.json.configuration.namingStrategy == null) {
                "KotlinxApiRenderer does not support a Json with a namingStrategy yet"
            }
            // It also puts a discriminator on plain classes, which the schemas would not have.
            require(json.json.configuration.classDiscriminatorMode != ClassDiscriminatorMode.ALL_JSON_OBJECTS) {
                "KotlinxApiRenderer does not support classDiscriminatorMode ALL_JSON_OBJECTS"
            }
        }

        /**
         * Renders [api] as http4k does for any kotlinx.serialization format, then writes the schemas of this renderer
         * in the form of the document's OpenAPI version and sorts `components/schemas` by name.
         */
        override fun api(api: Api<JsonElement>): JsonElement = inForm(openApi3.api(api), SchemaForm.of(api.openapi))

        /**
         * Renders the schema of [obj] from its descriptor when it is an instance of a `@Serializable` class or
         * object, otherwise as http4k does. The result is a reference to the schema, which is named [overrideDefinitionId]
         * or [refModelNamePrefix] followed by the serial name, with every schema it reaches as a definition. The
         * definitions are in the OpenAPI 3.0 form, because the version of the document is only known to [api].
         */
        override fun toSchema(
            obj: Any,
            overrideDefinitionId: String?,
            refModelNamePrefix: String?,
        ): JsonSchema<JsonElement> {
            val cached = walked[obj.javaClass]
            val schema =
                cached
                    ?: objectSerializerOf(obj)?.let { walker.walk(it.descriptor) }
                    ?: return delegate(obj, overrideDefinitionId, refModelNamePrefix)
            val rendered = render(obj, schema, overrideDefinitionId, refModelNamePrefix)
            if (cached == null) walked.putIfAbsent(obj.javaClass, schema)
            return rendered
        }

        private fun inForm(
            document: JsonElement,
            form: SchemaForm,
        ): JsonElement {
            val root = document as? JsonObject ?: return document
            val components = root["components"] as? JsonObject ?: return document
            val schemas = components["schemas"] as? JsonObject ?: return document
            val written =
                schemas.toSortedMap().mapValues { (name, schema) ->
                    registry.modelOf(name)?.toJson({ it }, form, registry.defaultsOf(name).orEmpty()) ?: schema
                }
            return JsonObject(root + ("components" to JsonObject(components + ("schemas" to JsonObject(written)))))
        }

        private fun objectSerializerOf(obj: Any): KSerializer<Any>? {
            if (obj is JsonElement) return null
            val serializer = json.json.serializersModule.serializerOrNull(obj.javaClass) ?: return null
            val kind = serializer.descriptor.kind
            return serializer.takeIf { kind == StructureKind.CLASS || kind == StructureKind.OBJECT }
        }

        private fun delegate(
            obj: Any,
            overrideDefinitionId: String?,
            refModelNamePrefix: String?,
        ): JsonSchema<JsonElement> {
            val schema = openApi3.toSchema(obj, overrideDefinitionId, refModelNamePrefix)
            JsonSchemaAccess.definitions(schema).keys.forEach(registry::registerDelegated)
            return schema
        }

        private fun render(
            obj: Any,
            schema: WalkedSchema,
            overrideDefinitionId: String?,
            refModelNamePrefix: String?,
        ): JsonSchema<JsonElement> {
            fun documentName(name: String): String =
                SchemaNames.sanitize(
                    if (name == schema.root && overrideDefinitionId != null) overrideDefinitionId else refModelNamePrefix.orEmpty() + name,
                )

            val models = LinkedHashMap<String, SchemaModel>(schema.definitions.size * 2)
            for ((name, definition) in schema.definitions) {
                val documentName = documentName(name)
                val model = definition.model.renamed(::documentName)
                registry.register(documentName, definition.descriptor.serialName, definition.descriptor, model)
                check(models.put(documentName, model) == null) {
                    "Schema name '${SchemaNames.shorten(documentName)}' is used twice by ${SchemaNames.shorten(schema.root)}"
                }
            }
            resolveDefaults(obj, schema, ::documentName)
            val definitions =
                models.mapValuesTo(LinkedHashMap<String, JsonElement>(models.size * 2)) { (name, model) ->
                    model.toJson({ it }, SchemaForm.NULLABLE_KEYWORD, registry.defaultsOf(name).orEmpty())
                }
            return factory.create(schemaRef(documentName(schema.root)), definitions)
        }

        /** Reads defaults from [obj] while a definition of [schema] with optional properties lacks one of its class. */
        private fun resolveDefaults(
            obj: Any,
            schema: WalkedSchema,
            documentName: (String) -> String,
        ) {
            val told = probed.computeIfAbsent(obj.javaClass) { ConcurrentHashMap.newKeySet() }
            val unresolved =
                schema.definitions.any { (name, definition) ->
                    definition.optionalElements.isNotEmpty() && documentName(name) !in told
                }
            if (!unresolved) return
            val serializer = objectSerializerOf(obj) ?: return
            defaultValues.probe(serializer, obj, schema).forEach { (name, defaults) ->
                val documentName = documentName(name)
                if (documentName !in told) {
                    registry.registerDefaults(documentName, defaults)
                    told.add(documentName)
                }
            }
        }
    }
