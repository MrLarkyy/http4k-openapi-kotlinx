package sample

import org.http4k.contract.openapi.ApiInfo

/**
 * The sample is compiled against the lowest http4k and also runs on newer ones, whose `ApiInfo` constructor differs,
 * so no compiled constructor call links on both.
 */
internal object SampleApiInfo {
    fun create(title: String): ApiInfo {
        // The synthetic constructor for default arguments takes a primitive mask, which cannot be left null.
        val constructor =
            ApiInfo::class.java.constructors
                .filter { !it.isSynthetic }
                .maxBy { it.parameterCount }
        val arguments = arrayOfNulls<Any>(constructor.parameterCount)
        arguments[0] = title
        arguments[1] = "v1"
        return constructor.newInstance(*arguments) as ApiInfo
    }
}
