package elovaire.music.droidbeauty.app.data.library

/** MediaStore, SAF, local-file and NAS identities share a non-zero signed ID domain. */
internal fun isValidMediaId(id: Long): Boolean = id != 0L

// Short decimal IDs cannot overflow. Delegate signs, Unicode and larger IDs to Kotlin.
internal fun String.decimalAt(start: Int, end: Int): Long? {
    if (end - start in 1..18) {
        var id = 0L
        for (index in start until end) {
            val digit = this[index] - '0'
            if (digit !in 0..9) return substring(start, end).toLongOrNull()
            id = id * 10 + digit
        }
        return id
    }
    return substring(start, end).toLongOrNull()
}

/** Returns a flattened acyclic relocation map, or null when the input is malformed. */
internal fun canonicalizeMediaIdRelocations(
    replacements: Map<Long, Long>,
): Map<Long, Long>? {
    if (replacements.isEmpty()) return emptyMap()
    var hasChains = false
    val canonical = LinkedHashMap<Long, Long>(replacements.size)
    replacements.forEach { (source, directTarget) ->
        if (!isValidMediaId(source) || !isValidMediaId(directTarget)) return null
        if (source in canonical) return@forEach
        if (directTarget !in replacements) {
            canonical[source] = directTarget
            return@forEach
        }
        hasChains = true
        val visited = HashSet<Long>()
        val path = ArrayList<Long>()
        var current = source
        while (true) {
            val resolved = canonical[current]
            if (resolved != null) {
                current = resolved
                break
            }
            val next = replacements[current] ?: break
            if (next == current || !visited.add(current)) return null
            path.add(current)
            current = next
        }
        path.forEach { canonical[it] = current }
    }
    if (!hasChains) return canonical
    return replacements.keys.associateWithTo(LinkedHashMap(replacements.size)) { canonical.getValue(it) }
}
