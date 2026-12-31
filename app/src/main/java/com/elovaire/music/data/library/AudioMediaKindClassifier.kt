package elovaire.music.droidbeauty.app.data.library

import elovaire.music.droidbeauty.app.domain.model.AudioMediaKind
import java.util.Locale

/** A conservative, deterministic classifier shared by every library source. */
internal object AudioMediaKindClassifier {
    fun classify(
        isAudiobook: Boolean?,
        extension: String?,
        relativePath: String?,
        absolutePath: String?,
        sourcePath: String? = null,
    ): AudioMediaKind {
        if (isAudiobook == true) return AudioMediaKind.Audiobook
        if (extension.normalizeExtension() == "m4b") return AudioMediaKind.Audiobook
        return if (
            isAudiobooksPath(relativePath) ||
            isAudiobooksPath(absolutePath) ||
            isAudiobooksPath(sourcePath)
        ) {
            AudioMediaKind.Audiobook
        } else {
            AudioMediaKind.Music
        }
    }

    private fun isAudiobooksPath(path: String?): Boolean {
        path ?: return false
        var start = 0
        for (end in 0..path.length) {
            if (end < path.length && path[end] != '/' && path[end] != '\\') continue
            if (end - start == AUDIOBOOKS_SEGMENT.length &&
                path.regionMatches(start, AUDIOBOOKS_SEGMENT, 0, AUDIOBOOKS_SEGMENT.length, ignoreCase = true)
            ) {
                // Unicode case folding can match characters that ROOT lowercasing does not.
                if ((start until end).all { path[it].code < 128 } ||
                    path.substring(start, end).lowercase(Locale.ROOT) == AUDIOBOOKS_SEGMENT) return true
            }
            start = end + 1
        }
        return false
    }

    private const val AUDIOBOOKS_SEGMENT = "audiobooks"

    private fun String?.normalizeExtension(): String? = this
        ?.trim()
        ?.removePrefix(".")
        ?.lowercase(Locale.ROOT)
        ?.takeIf(String::isNotBlank)
}
