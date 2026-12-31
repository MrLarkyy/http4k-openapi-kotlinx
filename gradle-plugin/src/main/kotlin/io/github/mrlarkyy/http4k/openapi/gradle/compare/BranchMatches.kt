package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * Which branches of two compositions stand for each other: those with the same `$ref`, the others when they are equal.
 * With [pairsInline] the inline branches that are left are the same one, edited, when each side has exactly one.
 */
internal class BranchMatches(
    old: List<SchemaShape>,
    new: List<SchemaShape>,
    pairsInline: Boolean,
) {
    /** For each branch of the new composition the index of the old one that it was; `null` for an added one. */
    val origins: List<Int?>

    /** The indices of the old branches that no new one stands for. */
    val removed: List<Int>

    init {
        val unmatched = LinkedHashMap<Any, ArrayDeque<Int>>()
        old.forEachIndexed { index, branch -> unmatched.getOrPut(branch.ref ?: branch) { ArrayDeque() }.add(index) }
        val matched = new.map { branch -> unmatched[branch.ref ?: branch]?.removeFirstOrNull() }
        val left = unmatched.values.flatten()
        val before = left.filter { old[it].ref == null }.singleOrNull()
        val after = new.indices.filter { matched[it] == null && new[it].ref == null }.singleOrNull()
        if (pairsInline && before != null && after != null) {
            origins = matched.mapIndexed { index, origin -> if (index == after) before else origin }
            removed = left - before
        } else {
            origins = matched
            removed = left
        }
    }
}
