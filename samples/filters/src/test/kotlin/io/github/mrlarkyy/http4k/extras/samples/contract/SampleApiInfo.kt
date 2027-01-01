package io.github.mrlarkyy.http4k.extras.samples.contract

import org.http4k.contract.openapi.ApiInfo

/**
 * Builds an [ApiInfo] on every tested http4k version.
 *
 * The constructor changed in http4k 6.54.0.0 and these tests are compiled once, so no compiled call links on both.
 */
internal object SampleApiInfo {
    fun create(
        title: String,
        version: String,
    ): ApiInfo {
        val constructors = ApiInfo::class.java.constructors
        val string = String::class.java
        val threeStrings = constructors.firstOrNull { it.parameterTypes.toList() == listOf(string, string, string) }
        if (threeStrings != null) return threeStrings.newInstance(title, version, null) as ApiInfo

        val license = Class.forName("org.http4k.contract.openapi.ApiLicense")
        val withLicense = ApiInfo::class.java.getConstructor(string, string, string, string, license)
        return withLicense.newInstance(title, version, null, null, null)
    }
}
