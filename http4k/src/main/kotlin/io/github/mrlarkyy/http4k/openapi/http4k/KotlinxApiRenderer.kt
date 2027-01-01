package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.ClassCache
import io.github.mrlarkyy.http4k.openapi.http4k.internal.DefaultValues
import io.github.mrlarkyy.http4k.openapi.http4k.internal.DefinitionRegistry
import io.github.mrlarkyy.http4k.openapi.http4k.internal.DescriptorEquivalence
import io.github.mrlarkyy.http4k.openapi.http4k.internal.DescriptorWalker
import io.github.mrlarkyy.http4k.openapi.http4k.internal.DocumentNames
import io.github.mrlarkyy.http4k.openapi.http4k.internal.ElementResolver
import io.github.mrlarkyy.http4k.openapi.http4k.internal.ExampleCheck
import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaFactory
import io.github.mrlarkyy.http4k.openapi.http4k.internal.OmittedDefaults
import io.github.mrlarkyy.http4k.openapi.http4k.internal.PolymorphicDescriptors
import io.github.mrlarkyy.http4k.openapi.http4k.internal.SCHEMA_REF_PREFIX
import io.github.mrlarkyy.http4k.openapi.http4k.internal.SchemaForm
import io.github.mrlarkyy.http4k.openapi.http4k.internal.SchemaNames
import io.github.mrlarkyy.http4k.openapi.http4k.internal.WalkedSchema
import io.github.mrlarkyy.http4k.openapi.http4k.internal.collectOperationSchemaNames
import io.github.mrlarkyy.http4k.openapi.http4k.internal.collectSchemaNames
import io.github.mrlarkyy.http4k.openapi.http4k.internal.renamed
import io.github.mrlarkyy.http4k.openapi.http4k.internal.repaired
import io.github.mrlarkyy.http4k.openapi.http4k.internal.schemaRef
import io.github.mrlarkyy.http4k.openapi.http4k.internal.toJson
import io.github.mrlarkyy.http4k.openapi.http4k.internal.withRenamedOperationRefs
import io.github.mrlarkyy.http4k.openapi.http4k.internal.withoutEmptyRequired
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.ClassDiscriminatorMode
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.serializerOrNull
import org.http4k.contract.jsonschema.JsonSchema
import org.http4k.contract.openapi.ApiRenderer
import org.http4k.contract.openapi.v3.Api
import org.http4k.contract.openapi.v3.OpenApi3ApiRenderer
import org.http4k.format.ConfigurableKotlinxSerialization
import org.http4k.format.KotlinxSerialization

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
 * Instantiations of one generic class, such as `Box<Int>` and `Box<String>`, are separate schemas. A document with one
 * of them calls it `Box`; a document with several calls each after its element types, such as `Box_Int` and
 * `Box_String`, with a digest where those are equal. The same holds for any classes that share a serial name, element
 * names and optionality. Instantiations of a generic sealed type are separate too: they share serial name,
 * discriminator and subclasses, and are called after the element types of their subclasses, such as `Result_Int`.
 * A generic base of open polymorphism carries no type argument, so it is one schema. Inside another generic class, or
 * below the first level of a recursive type, some Kotlin versions drop the type argument of a generic sealed type and
 * describe it as `kotlin.Unit`; its values, like those of any `Unit` property, accept any JSON. On Kotlin 2.2.0, a
 * list, map or generic class of such a type inside a generic class, and a recursive generic sealed type, do not work:
 * kotlinx.serialization itself fails to encode them.
 *
 * A name given by `overrideDefinitionId` is never changed. When it renames a type that others refer back to, those
 * types refer to that name and are called `<id>_<Name>`, such as `First_Pong` for a `Pong` that refers to a `Ping`
 * with the id `First`; elsewhere they keep their names. An id that equals a number this renderer had to add, such as
 * `Box-2`, fails. So does an id that equals the name of another schema, such as the shared serial name of two classes.
 * A hand-written descriptor of a generic class is only told apart at any depth when it passes its type parameters to
 * `buildClassSerialDescriptor`, as kotlinx.serialization documents.
 *
 * A non-empty list, set or object array of one `@Serializable` class as a body example is an `array` of that class.
 * Its items have no discriminator, also when the class is a subtype of a sealed or open hierarchy.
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
 * Default values come from the example of the body: it is encoded and decoded again without the optional properties
 * and with changed values, whatever `encodeDefaults` says, so the constructors and serializers of your classes run
 * several times, also with values that are not in your example. A property gets no `default` (and stays optional) when
 * its class does not occur in any example that can be decoded, when the value is longer than 4096 characters of JSON
 * or is no finite number, or when it is not constant: random, clock, copied from another property, or different in two
 * objects of an example, two examples or two classes with one serial name. Each object has to get the same value also
 * while it keeps the other values that the example gives it, so a property without which its object is then rejected
 * has no `default`, even when it is constant. A class has no defaults at all when one of its objects in an example is
 * rejected without its optional properties, when it has more than 256 different examples, or when these together are
 * too large, or have its objects too deep inside each other, to be read that often.
 *
 * A `default` is kept only when every other value of the object was seen to go away without changing it, so a value
 * that accepts no change, such as a checked plan name, removes the `default` of the other properties. An optional
 * property is changed from its default and from the value in your example. When a class occurs several times in an
 * example, its objects change together. An object that does not come back with the values it was given counts as
 * rejected, such as one that a serializer skips, replaces or corrects. When one of several is rejected, or a set drops
 * one for another with different values, each of them is decoded without the others, unless there are more than 16
 * different ones.
 *
 * The size of a collection has to be seen to grow too: when no larger list, set or map is accepted, the other
 * properties have no `default`. The added entry differs from the last one in all of its properties where that is
 * accepted, otherwise in fewer or in none, and the entries are also tried with the last one in front, so that a default
 * that compares them is left out. A collection that has every value of an enum or a `Boolean`, as items or as keys,
 * needs no larger one.
 *
 * The same holds inside a value that takes the place of a `null`, an empty collection, a left out property or another
 * subclass, whether it is the one of your example or a made-up one, and inside every value that is made up inside a
 * made-up one. Each subclass that such a value may hold is tried, and in a map each key of an enum or a `Boolean`. With
 * more than 256 choices of subclasses the value counts as one that accepts no change, and so does one with a subclass
 * of which no value can be made up, because its required classes are nested too deeply or have an overridden type, or
 * of which none is accepted. With more than eight made-up values inside each other, the properties of the object have
 * no `default`.
 *
 * A type that contains itself has no last value to make up, so a value is made up inside one of its own type once, and
 * the places inside that one stay as they are: with `val parent: Person? = null` and no parent in the example,
 * `parent?.parent?.name ?: "x"` is seen to change and has no `default`, while `parent?.parent?.parent?.name ?: "x"`
 * passes as constant.
 *
 * A required, non-null `@Contextual` property of the class itself, with a serializer in the module of the format and an
 * entry in [SchemaOverrides], that the example writes as a JSON string, number or boolean is changed as that scalar: a
 * text or number keeps the other defaults only when every character of it was seen to change in a text of the same
 * length in the same object, apart from spaces and `- . : _ / ,`, and from the `T` and `Z` of an ISO date or time. A
 * change of the letter case alone does not count. So a check that allows only a few currencies or wants a check digit,
 * as in an IBAN, still leaves them out, and so does a symbol such as `$` or `@` that no accepted change replaces. The
 * minus of the first number, the letter case and the `Z` of an ISO time are changed too, and zero, midnight and
 * 1970-01-01 are tried, so that a default that tells them is left out where the changed value is accepted.
 *
 * kotlinx.serialization does not say what a default expression reads. Beside such a contextual value a default is
 * therefore left out when a trial decoding shows that it needs the value: the object is decoded with `null` in place of
 * the value, beside the other values of your example and beside each changed value that is accepted (of a text or of
 * another contextual value only the first three changes), and a default that fails then, such as
 * `total.amount.length`, is left out. Contextual values of one class that are equal are replaced together, for a
 * default such as `if (from == to) from.decimals else 0`. When the class itself reads the value, in an `init` block or
 * for a `@Transient` property, or when it is in a set that reads it for its hash code or in an outer class that reads
 * it, none of the properties have a `default`. Neither have they where a serializer skips or replaces an object that is
 * rejected, because that would hide a default that fails without the value.
 *
 * Such trials cannot prove that a default never reads the value. A default that reads it only under a condition is
 * published as if it were constant unless a decoding with `null` in place of the value meets that condition; that the
 * example itself meets it is not enough. One that reads the value inside `runCatching` or `try` is published too, as is
 * one where a serializer of the object, or of what holds it, replaces a JSON `null` with a value but rejects a missing
 * key. When a default of yours reads a contextual value under a condition, leave it out with
 * [SchemaOverrides.Builder.withoutDefault], which is described below.
 *
 * Every other value of a type with an entry in [SchemaOverrides], and one that does not look like its descriptor, counts
 * as a value that accepts no change, whatever the example holds: an optional or nullable property, one of a class
 * inside the property, one in a value class, a list item, a map key or value, a JSON object or array, a text without
 * letters or digits or longer than 64 characters. A property that is or contains such a value therefore removes the
 * `default` of every other property of its class.
 *
 * What no run shows passes as constant: a comparison of a whole value with one that neither an example nor a changed
 * value has, such as `country == "CZ"` without a Czech example or a look into a fixed map, a comparison of two values
 * that no run makes equal, other than contextual ones of the class itself, a condition on a combination of values that
 * was not tried, where the inside of a made-up second item or entry is changed only all at once, a part of a text that
 * a check keeps the same in every accepted value, what all tried texts of a contextual value have in common when a
 * default reads it as a text, such as the length in `"$total".length`, a condition on another default that is computed
 * itself, a size of a collection more than two entries away from the one in the example, a relation of its
 * entries that needs one the class rejects, a fallback behind a place that stays as it is inside a type that contains
 * itself, what one of more than 16 different objects shows only with a value that another of them rejects, random
 * values with few outcomes, a coarse clock such as the current date, and anything from outside the object, such as the
 * environment. Nor is it noticed when a serializer or a set replaces an object by one whose JSON does not show the
 * difference, for example because the differing property is never encoded with its default, so a `default` may be
 * written that the original object would have contradicted. The document then shows the value of that moment, so keep
 * secrets out of default arguments, or leave their `default` out with [SchemaOverrides.Builder.withoutDefault] or
 * [SchemaOverrides.Builder.withoutDefaults].
 *
 * `withoutDefault` names the concrete class that has the property; an unknown serial name, or that of a sealed or open
 * base, has no effect. It also leaves out every `default` that holds a value of that class, such as that of a
 * property `val item: Item = Item()`, also inside a list, a map, a value class or a subclass of a sealed or open
 * hierarchy, and every `default` in the same example with the text of the omitted one, or with that text in it when it
 * has at least 4 characters. Of an object, a list or a map, the texts are the values and the keys of a map, not the
 * names of properties and subclasses. When the class rejects its objects in an example without the omitted property,
 * its text is not known, so every `default` with a text in it is left out.
 *
 * Where the descriptors do not tell what a `default` holds, `withoutDefault` leaves it out as well: one with a value of
 * a contextual serializer, of an overridden type that its descriptor does not call a primitive or an enum, of a type
 * argument described as `kotlin.Unit`, or with JSON that differs from its descriptor. A serializer with another
 * serial name that writes the class itself, as a string, a class or a map, is not recognised: name the property that
 * holds such a value too, or use `withoutDefaults`. The example of a body is published as given, with every value in it.
 *
 * The JSON that the example is written as must have the JSON types of its schema, such as a string where the schema
 * says `string`; otherwise rendering fails with an [IllegalArgumentException] naming the path, as a serializer that
 * writes something else than its descriptor says would give a wrong schema.
 *
 * A value class is rendered as what it wraps, also as a list item, map value, map key or body example, and `null` is
 * allowed when the property or anything it wraps allows it. `UByte`, `UShort`, `UInt` and `ULong` are integers with a
 * `minimum` of 0. A value class that wraps itself, directly or through lists and maps, fails at the depth limit.
 *
 * A type with an entry in [SchemaOverrides] is that schema wherever it occurs, inline and with the nullability of the
 * property, and nothing behind it is read, so it has no defaults of its own. A contextual element is found by its class
 * and otherwise, like every other type, by its serial name; the example of a body also by its class, and such an
 * example of any kind becomes a component. A map key needs an override with a scalar `type`. An override of a
 * polymorphic base replaces the whole choice, while one of a subclass inside a choice fails.
 *
 * Everything else fails with an [IllegalArgumentException] that names
 * the path to the property: maps with other keys, `JsonElement` types and contextual serializers, both of which an
 * override describes. So do a polymorphic type without registered subclasses, with a
 * subclass that is no class or object or has a property named like the discriminator, or with `useArrayPolymorphism`
 * or `classDiscriminatorMode = NONE`. A [json] with a naming strategy or `classDiscriminatorMode = ALL_JSON_OBJECTS`
 * is rejected too.
 *
 * Examples that this renderer cannot read a descriptor from, such as JSON elements, strings, numbers, generic classes
 * or types without a class or object descriptor, are rendered by http4k's [OpenApi3ApiRenderer] as without this
 * renderer, which also covers the probe that http4k renders first. The example of a subtype of a sealed or open
 * hierarchy is rendered as that concrete class, without a discriminator.
 *
 * Use one instance per contract: an instance owns its name registry, which is what detects name collisions, and its
 * class cache, and it is safe for concurrent use. The cache lives as long as the instance and keeps, for at most
 * [SchemaLimits] `maxDefinitions` classes, what the descriptor said and what the examples told about defaults, so a
 * descriptor is read once: callers that ask for the same class at the same time wait for the first. A class beyond
 * that bound is read again on every rendering. When a constructor or serializer of your classes calls the renderer
 * while it is reading a class, that call does not wait, and what it reads about a new class is not kept.
 *
 * @param json the http4k kotlinx.serialization format of the contract; its serializers module finds the serializers.
 * @param limits how large the schemas may get; the constructor without it uses the default [SchemaLimits].
 * @param overrides schemas that replace what the descriptors say; the other constructors have none.
 */
@OptIn(ExperimentalSerializationApi::class)
public class KotlinxApiRenderer
    public constructor(
        private val json: ConfigurableKotlinxSerialization,
        limits: SchemaLimits,
        private val overrides: SchemaOverrides,
    ) : ApiRenderer<Api<JsonElement>, JsonElement> {
        /** A renderer for the schemas of [json] within [limits], without [SchemaOverrides]. */
        public constructor(
            json: ConfigurableKotlinxSerialization,
            limits: SchemaLimits,
        ) : this(json, limits, SchemaOverrides.Builder().build())

        /** A renderer for the schemas of [json] with the default [SchemaLimits]. */
        @JvmOverloads
        public constructor(json: ConfigurableKotlinxSerialization = KotlinxSerialization) : this(json, SchemaLimits())

        private val openApi3 = OpenApi3ApiRenderer(json)
        private val walker = DescriptorWalker(json.json, limits.maxDepth, limits.maxDefinitions, overrides)
        private val registry =
            DefinitionRegistry(
                limits.maxDefinitions,
                DescriptorEquivalence(PolymorphicDescriptors(json.json), limits.maxDepth, limits.maxDefinitions),
            )
        private val defaultValues = DefaultValues(json.json, limits.maxDepth, limits.maxDefinitions, overrides)
        private val resolver = ElementResolver(limits.maxDepth, overrides)
        private val omittedDefaults = OmittedDefaults(overrides.omittedDefaults, PolymorphicDescriptors(json.json), resolver)
        private val exampleCheck = ExampleCheck(limits.maxDepth)
        private val factory = JsonSchemaFactory.resolve()

        // Every class is asked for its defaults, because classes with one schema name may have different ones.
        private val classes = ClassCache(limits.maxDefinitions)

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
         * in the form of the document's OpenAPI version, names the instantiations of generic classes after their
         * element types, and sorts `components/schemas` by name. A schema that an operation or webhook refers to and
         * that http4k left out, as 6.0.0.0 does for webhook bodies, is added.
         *
         * A `description` without a value and an empty `required` list are left out. Several examples of one request body or response become the
         * schema itself when they have the same one, and otherwise an `anyOf` of their schemas instead of http4k's
         * `oneOf`. Several examples of a form give an object without its fields, which http4k leaves out.
         */
        override fun api(api: Api<JsonElement>): JsonElement {
            val assembled = openApi3.api(api)
            val repaired = (assembled as? JsonObject)?.repaired(api.paths, api.webhooks.orEmpty()) ?: assembled
            return inForm(repaired, SchemaForm.of(api.openapi))
        }

        /**
         * Renders the schema of [obj] from its descriptor when it is an instance of a `@Serializable` class or
         * object, otherwise as http4k does. The result is a reference to the schema, which is named [overrideDefinitionId]
         * or [refModelNamePrefix] followed by the serial name, with every schema it reaches as a definition. A
         * non-empty `Iterable` or object array of instances of one such class is an `array` of that reference.
         *
         * The definitions are in the OpenAPI 3.0 form, because the version of the document is only known to [api].
         * For the same reason further instantiations of a generic class are called `Box-2` and so on here; [api]
         * gives them their document names.
         */
        override fun toSchema(
            obj: Any,
            overrideDefinitionId: String?,
            refModelNamePrefix: String?,
        ): JsonSchema<JsonElement> =
            fromDescriptor(listOf(obj), overrideDefinitionId, refModelNamePrefix) { it }
                ?: listSchema(obj, overrideDefinitionId, refModelNamePrefix)
                ?: delegate(obj, overrideDefinitionId, refModelNamePrefix)

        private fun listSchema(
            obj: Any,
            overrideDefinitionId: String?,
            refModelNamePrefix: String?,
        ): JsonSchema<JsonElement>? {
            val items =
                when (obj) {
                    is Iterable<*> -> obj.toList()
                    is Array<*> -> obj.toList()
                    else -> return null
                }
            val examples = items.filterNotNull()
            val type = examples.firstOrNull()?.javaClass ?: return null
            if (examples.size != items.size || examples.any { it.javaClass != type }) return null
            return fromDescriptor(examples, overrideDefinitionId, refModelNamePrefix) { reference ->
                JsonObject(mapOf("type" to JsonPrimitive("array"), "items" to reference))
            }
        }

        private fun inForm(
            document: JsonElement,
            form: SchemaForm,
        ): JsonElement {
            val root = document as? JsonObject ?: return document
            val components = root["components"] as? JsonObject ?: return document
            val rendered = components["schemas"] as? JsonObject ?: return document
            val schemas = completed(root, rendered)
            val owners = registry.ownersOf(schemas.keys)
            val names = DocumentNames(owners).resolve()
            val written = sortedMapOf<String, JsonElement>()
            for ((name, schema) in schemas) {
                val model = owners[name]?.model?.get()
                val documentName = names[name] ?: name
                val node = model?.toJson({ names[it] ?: it }, form, registry.defaultsOf(name).orEmpty()) ?: schema
                check(written.put(documentName, node) == null) {
                    "Schema name '${SchemaNames.shorten(documentName)}' is used by two different schemas"
                }
            }
            val refs =
                names.entries
                    .filter { (name, documentName) -> name != documentName }
                    .associate { (name, documentName) -> SCHEMA_REF_PREFIX + name to SCHEMA_REF_PREFIX + documentName }
            val renamed = if (refs.isEmpty()) root else root.withRenamedOperationRefs(refs)
            return JsonObject(renamed + ("components" to JsonObject(components + ("schemas" to JsonObject(written)))))
        }

        // http4k 6.0.0.0 leaves the schemas of webhook bodies out of the components, so they come from the registry.
        private fun completed(
            document: JsonObject,
            rendered: JsonObject,
        ): Map<String, JsonElement> {
            val schemas = LinkedHashMap<String, JsonElement>(rendered)
            val open = ArrayList<String>()
            document.collectOperationSchemaNames(open)
            while (open.isNotEmpty()) {
                val name = open.removeAt(open.lastIndex)
                if (name in schemas) continue
                val model = registry.ownersOf(setOf(name))[name]?.model?.get()
                if (model != null) {
                    // Only a place for the name: the schema is written from the model like all of this renderer.
                    schemas[name] = JsonObject(emptyMap())
                    model.renamed { it.also(open::add) }
                } else {
                    val delegated = registry.delegatedSchema(name) ?: continue
                    schemas[name] = delegated.withoutEmptyRequired()
                    delegated.collectSchemaNames(open, inSchema = true)
                }
            }
            return schemas
        }

        private fun objectSerializerOf(obj: Any): KSerializer<Any>? {
            val serializer = json.json.serializersModule.serializerOrNull(obj.javaClass) ?: return null
            // An override says what the schema is, whatever the kind of the descriptor.
            if (resolver.resolve(serializer.descriptor, obj.javaClass).override != null) return serializer
            if (obj is JsonElement) return null
            val kind = serializer.descriptor.kind
            return serializer.takeIf { kind == StructureKind.CLASS || kind == StructureKind.OBJECT }
        }

        private fun delegate(
            obj: Any,
            overrideDefinitionId: String?,
            refModelNamePrefix: String?,
        ): JsonSchema<JsonElement> {
            val schema = openApi3.toSchema(obj, overrideDefinitionId, refModelNamePrefix)
            JsonSchemaAccess.definitions(schema).forEach(registry::registerDelegated)
            return schema
        }

        // The schema of the one class of the examples, or null when this renderer cannot read a descriptor from it.
        private fun fromDescriptor(
            examples: List<Any>,
            overrideDefinitionId: String?,
            refModelNamePrefix: String?,
            node: (JsonObject) -> JsonObject,
        ): JsonSchema<JsonElement>? {
            val type = examples.first().javaClass
            val serializer = objectSerializerOf(examples.first()) ?: return null
            val known = classes.entryOf(type)
            val schema = known.walk { walker.walk(serializer.descriptor, type) }
            // Checked before any name is registered, so a rejected example leaves nothing behind.
            val encoded =
                examples.map { example ->
                    example to defaultValues.encode(serializer, example)?.also { exampleCheck.check(schema, it) }
                }
            val names = registry.register(schema, overrideDefinitionId, refModelNamePrefix.orEmpty())
            val clockChecked = HashSet<String>()
            encoded.forEach { (example, written) ->
                if (written is JsonObject) {
                    resolveDefaults(known, serializer, written, schema, clockChecked, names::getValue)
                }
            }
            val definitions = LinkedHashMap<String, JsonElement>(schema.definitions.size * 2)
            for ((local, definition) in schema.definitions) {
                val name = names.getValue(local)
                val model = definition.model.renamed(names::getValue)
                definitions[name] = model.toJson({ it }, SchemaForm.NULLABLE_KEYWORD, registry.defaultsOf(name).orEmpty())
            }
            return factory.create(node(schemaRef(names.getValue(schema.root))), definitions)
        }

        /**
         * Registers the defaults that the [encoded] example of the class of [known] tells about the definitions of
         * [schema] under their [documentName], without those that the overrides leave out.
         */
        private fun resolveDefaults(
            known: ClassCache.Entry,
            serializer: KSerializer<Any>,
            encoded: JsonObject,
            schema: WalkedSchema,
            clockChecked: MutableSet<String>,
            documentName: (String) -> String,
        ) {
            // Without any default to write, the constructors need not run again.
            if (overrides.omitsAllDefaults || schema.definitions.values.all { it.optionalElements.isEmpty() }) return
            val defaults =
                known.defaultsOf(encoded) { budget ->
                    defaultValues.probe(serializer, encoded, schema, clockChecked, budget)
                }
                    // A class over its limits has no defaults at all, so it does not matter which example came first. One
                    // that is being read has an empty map instead and registers nothing, as its defaults are still to come.
                    ?: schema.definitions.keys.associateWith { emptyMap() }
            defaults.forEach { (name, values) ->
                registry.registerDefaults(documentName(name), omittedDefaults.without(schema.definitions.getValue(name), values))
            }
        }
    }
