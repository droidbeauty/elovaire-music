package elovaire.music.droidbeauty.app.data.artwork

import java.io.File

/** Capture file metadata once per trim so sorting never queries the filesystem. */
internal class ArtworkCacheEntry(val file: File, val size: Long = file.length()) {
    val modified = file.lastModified()
}
