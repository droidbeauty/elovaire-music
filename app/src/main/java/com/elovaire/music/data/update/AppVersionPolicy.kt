package elovaire.music.droidbeauty.app.data.update

internal object AppVersionPolicy {
    fun normalize(raw: String): String = raw.trim().removePrefix("v").removePrefix("V")

    fun resolve(tagName: String, releaseName: String, assetFileName: String): String {
        fun candidate(value: String): String? {
            if (value.isBlank()) return null
            return VERSION_CANDIDATE_REGEX.find(value)?.groups?.get(1)?.value
        }

        return candidate(tagName) ?: candidate(releaseName)
            ?: candidate(if (assetFileName.endsWith(".apk", true)) assetFileName.dropLast(4) else assetFileName)
            ?: ""
    }

    fun isNewer(candidate: String, installed: String): Boolean = compare(candidate, installed) > 0

    fun isSame(left: String, right: String): Boolean {
        val leftVersion = parse(left) ?: return false
        val rightVersion = parse(right) ?: return false
        return leftVersion.compareTo(rightVersion) == 0
    }

    fun installerHandoffCompleted(
        installedVersion: String,
        expectedVersion: String,
        versionBeforeHandoff: String,
    ): Boolean {
        val installed = parse(installedVersion) ?: return false
        val expected = parse(expectedVersion) ?: return false
        val comparison = installed.compareTo(expected)
        return comparison == 0 || (comparison > 0 && installed > (parse(versionBeforeHandoff) ?: return false))
    }

    fun compare(left: String, right: String): Int {
        val leftVersion = parse(left) ?: return 0
        val rightVersion = parse(right) ?: return 0
        return leftVersion.compareTo(rightVersion)
    }

    private fun parse(raw: String): ComparableVersion? {
        val value = raw.trim()
        val start = if (value.startsWith('v') || value.startsWith('V')) 1 else 0
        var end = start
        while (end < value.length && (value[end] in '0'..'9' || value[end] == '.')) end++
        val numbers = value.substring(start, end).split('.', limit = 4)
        if (numbers.size > 3 || numbers.any { it.isEmpty() }) return null
        val preRelease = if (end == value.length) {
            emptyList()
        } else {
            val suffix = VERSION_SUFFIX_REGEX.matchEntire(value.substring(end)) ?: return null
            suffix.groupValues[1].takeIf(String::isNotEmpty)?.split('.') ?: emptyList()
        }
        return ComparableVersion(
            numbers[0].trimLeadingZeros(),
            numbers.getOrNull(1)?.trimLeadingZeros() ?: "0",
            numbers.getOrNull(2)?.trimLeadingZeros() ?: "0",
            preRelease,
        )
    }

    private fun String.trimLeadingZeros(): String = trimStart('0').ifEmpty { "0" }

    private data class ComparableVersion(
        val major: String,
        val minor: String,
        val patch: String,
        val preRelease: List<String>,
    ) : Comparable<ComparableVersion> {
        override fun compareTo(other: ComparableVersion): Int {
            compareNumeric(major, other.major).takeIf { it != 0 }?.let { return it }
            compareNumeric(minor, other.minor).takeIf { it != 0 }?.let { return it }
            compareNumeric(patch, other.patch).takeIf { it != 0 }?.let { return it }
            if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
            if (preRelease.isEmpty()) return 1
            if (other.preRelease.isEmpty()) return -1
            for (index in 0 until maxOf(preRelease.size, other.preRelease.size)) {
                val left = preRelease.getOrNull(index) ?: return -1
                val right = other.preRelease.getOrNull(index) ?: return 1
                if (left == right) continue
                val leftNumeric = left.all(Char::isDigit)
                val rightNumeric = right.all(Char::isDigit)
                if (leftNumeric && rightNumeric) {
                    compareNumeric(left.trimLeadingZeros(), right.trimLeadingZeros())
                        .takeIf { it != 0 }?.let { return it }
                    continue
                }
                if (leftNumeric != rightNumeric) return if (leftNumeric) -1 else 1
                return left.compareTo(right)
            }
            return 0
        }
    }

    private fun compareNumeric(left: String, right: String): Int = when {
        left.length != right.length -> left.length.compareTo(right.length)
        else -> left.compareTo(right)
    }

    private val VERSION_SUFFIX_REGEX = Regex(
        """(?i)^(?:-([0-9a-z-]+(?:\.[0-9a-z-]+)*+))?(?:\+[0-9a-z-]+(?:\.[0-9a-z-]+)*+)?$""",
    )
    private val VERSION_CANDIDATE_REGEX = Regex(
        """(?i)(?:^|[^0-9a-z.])v?([0-9]++(?:\.[0-9]++){1,2}+(?:-[0-9a-z-]++(?:\.[0-9a-z-]++)*+)?+(?:\+[0-9a-z-]++(?:\.[0-9a-z-]++)*+)?+)(?![0-9a-z+.-])""",
    )
}

internal fun shouldRunAutomaticUpdateCheck(
    lastSuccessfulWallTimeMs: Long,
    nowWallTimeMs: Long,
    lastFailureElapsedTimeMs: Long?,
    nowElapsedTimeMs: Long,
    successIntervalMs: Long,
    failureBackoffMs: Long,
): Boolean {
    val failureAge = lastFailureElapsedTimeMs?.let { nowElapsedTimeMs - it }
    if (failureAge != null && failureAge in 0 until failureBackoffMs) return false
    return nowWallTimeMs - lastSuccessfulWallTimeMs !in 0 until successIntervalMs
}
