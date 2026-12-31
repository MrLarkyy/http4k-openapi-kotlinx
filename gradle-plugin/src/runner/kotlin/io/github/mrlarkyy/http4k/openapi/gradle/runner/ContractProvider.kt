package io.github.mrlarkyy.http4k.openapi.gradle.runner

import org.http4k.core.Request
import org.http4k.core.Response
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** The function named [name], `com.example.ApiKt.api`, that supplies the contract's handler. */
internal class ContractProvider(
    private val name: String,
) {
    fun handler(): (Request) -> Response {
        val separator = name.lastIndexOf('.')
        require(separator > 0 && separator < name.lastIndex) {
            "'$name' is not a fully qualified function name such as com.example.ApiKt.api"
        }
        val type = load(name.substring(0, separator))
        val (method, receiver) = find(type, name.substring(separator + 1))
        val result = method.invoke(receiver)
        require(result is Function1<*, *>) {
            "the function returned ${result?.javaClass?.name ?: "null"}, not an HttpHandler"
        }
        @Suppress("UNCHECKED_CAST")
        return result as (Request) -> Response
    }

    private fun load(className: String): Class<*> {
        val type =
            try {
                // Not initialised here, so that a failing static initialiser surfaces when the function is used.
                Class.forName(className, false, javaClass.classLoader)
            } catch (missing: ClassNotFoundException) {
                throw IllegalArgumentException(
                    "class $className is not on the runtime classpath (top level functions of Api.kt live in the " +
                        "class ApiKt)",
                    missing,
                )
            }
        require(Modifier.isPublic(type.modifiers)) { "class $className is not public" }
        return type
    }

    private fun find(
        type: Class<*>,
        functionName: String,
    ): Pair<Method, Any?> {
        val candidates = type.methods.filter { it.name == functionName && it.parameterCount == 0 && !it.isBridge }
        candidates.firstOrNull { Modifier.isStatic(it.modifiers) }?.let { return it to null }
        val instance = type.fields.firstOrNull { it.name == "INSTANCE" && it.type == type }
        val member = candidates.firstOrNull()
        require(instance != null && member != null) {
            "class ${type.name} has no public function $functionName without parameters that is top level, " +
                "@JvmStatic or a member of an object"
        }
        return member to instance.get(null)
    }
}
