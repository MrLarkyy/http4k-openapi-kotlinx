package io.github.mrlarkyy.http4k.openapi.linkage

import java.lang.reflect.Member
import java.lang.reflect.Modifier

/**
 * Access control of JVMS 5.4.4 on loaded classes. Both functions return the access level that keeps the caller
 * out (`private`, `package-private` or `protected`), or null when the access is allowed.
 */
internal object AccessCheck {
    fun denied(
        type: Class<*>,
        caller: Class<*>,
    ): String? =
        // A protected nested class has a public class file; reflection shows the flag of its InnerClasses entry.
        if (Modifier.isPublic(type.modifiers) || Modifier.isProtected(type.modifiers) || samePackage(type, caller)) {
            null
        } else {
            "package-private"
        }

    /** [owner] is the class the reference names, which may inherit [member]. */
    fun denied(
        member: Member,
        owner: Class<*>,
        caller: Class<*>,
    ): String? {
        val declaring = member.declaringClass
        val modifiers = member.modifiers
        return when {
            Modifier.isPublic(modifiers) -> null
            Modifier.isPrivate(modifiers) -> if (caller.isNestmateOf(declaring)) null else "private"
            samePackage(declaring, caller) -> null
            !Modifier.isProtected(modifiers) -> "package-private"
            allowedForSubclass(declaring, Modifier.isStatic(modifiers), owner, caller) -> null
            else -> "protected"
        }
    }

    private fun allowedForSubclass(
        declaring: Class<*>,
        static: Boolean,
        owner: Class<*>,
        caller: Class<*>,
    ): Boolean =
        declaring.isAssignableFrom(caller) &&
            (static || owner.isAssignableFrom(caller) || caller.isAssignableFrom(owner))

    private fun samePackage(
        first: Class<*>,
        second: Class<*>,
    ): Boolean = first.classLoader === second.classLoader && first.packageName == second.packageName
}
