package elovaire.music.droidbeauty.app.data.audio

import elovaire.music.droidbeauty.app.platform.readWithProgress
import java.io.InputStream

internal enum class AudioContainerSignature {
    Mp3,
    Mp4,
    ThreeGp,
    AacAdts,
    Flac,
    Wav,
    OggVorbis,
    OggOpus,
    OggFlac,
    Amr,
    Matroska,
}

internal object AudioContainerSignatureDetector {
    fun read(input: InputStream): AudioContainerSignature? {
        // STREAMINFO is the largest fixed header. Only tagged files and Ogg need a deeper probe.
        var bytes = ByteArray(FLAC_STREAMINFO_BYTES)
        var total = 0
        while (total < bytes.size) {
            val count = input.readWithProgress(bytes, total)
            if (count < 0) break
            total += count
            if (total == FLAC_STREAMINFO_BYTES) {
                bytes = when {
                    bytes.matches(0, total, "ID3") && bytes.hasValidId3Header(0, total) -> bytes.copyOf(64 * 1024)
                    bytes.matches(0, total, "OggS") -> bytes.copyOf(
                        OGG_FIXED_HEADER_BYTES + 255 + MAX_OGG_IDENTIFICATION_PACKET_BYTES,
                    )
                    else -> break
                }
            }
        }
        return detect(bytes, total)
    }

    fun detect(bytes: ByteArray, length: Int = bytes.size): AudioContainerSignature? {
        val size = length.coerceIn(0, bytes.size)
        var start = 0
        while (bytes.matches(start, size, "ID3") && bytes.hasValidId3Header(start, size - start)) {
            var payload = 0
            for (index in start + 6 until start + ID3_HEADER_BYTES) {
                payload = (payload shl 7) or bytes[index].toInt()
            }
            val footer = bytes[start + 3].toInt() == 4 && bytes[start + 5].toInt() and 0x10 != 0
            val skip = ID3_HEADER_BYTES + payload + if (footer) ID3_HEADER_BYTES else 0
            if (skip >= size - start) return AudioContainerSignature.Mp3
            start += skip
        }
        // A probe may end inside the tag or before the first complete frame.
        return detectPayload(bytes, start, size - start) ?: if (start > 0) AudioContainerSignature.Mp3 else null
    }

    private fun detectPayload(bytes: ByteArray, start: Int, size: Int): AudioContainerSignature? {
        val end = start + size
        if (size >= 12 && (bytes.matches(start, end, "RIFF") || bytes.matches(start, end, "RF64")) &&
            bytes.matches(start + 8, end, "WAVE")
        ) return AudioContainerSignature.Wav
        if (bytes.matches(start, end, "fLaC") && bytes.hasFlacStreamInfo(start, size)) return AudioContainerSignature.Flac
        if (bytes.matches(start, end, "#!AMR\n") || bytes.matches(start, end, "#!AMR-WB\n")) return AudioContainerSignature.Amr
        if (bytes.matches(start, end, "OggS")) return detectOggCodec(bytes, start, size)
        if (size >= 12 && bytes.matches(start + 4, end, "ftyp")) {
            return detectIsoMedia(bytes, start, size)
        }
        if (size >= 4 && bytes[start] == 0x1a.toByte() && bytes[start + 1] == 0x45.toByte() && bytes[start + 2] == 0xdf.toByte() && bytes[start + 3] == 0xa3.toByte()) {
            return AudioContainerSignature.Matroska
        }
        if (size >= 2) {
            val first = bytes[start].toInt() and 0xff
            val second = bytes[start + 1].toInt() and 0xff
            if (first == 0xff && second and 0xf6 == 0xf0 && bytes.hasPlausibleAdtsHeader(start, size)) {
                return AudioContainerSignature.AacAdts
            }
            if (first == 0xff && second and 0xe0 == 0xe0 && bytes.isPlausibleMpegAudioHeader(start, size)) {
                return AudioContainerSignature.Mp3
            }
        }
        return null
    }

    private fun detectIsoMedia(bytes: ByteArray, start: Int, size: Int): AudioContainerSignature? {
        val end = start + size
        val boxSize = bytes.uint32(start)
        val brand = if (boxSize == 1L) {
            if (size < 20 || bytes[start + 8] < 0 ||
                (bytes.uint32(start + 8) == 0L && bytes.uint32(start + 12) < 24L)
            ) return null
            start + 16
        } else {
            if (boxSize in 2L..15L) return null
            start + 8
        }
        return if (bytes.matches(brand, end, "3g") || bytes.matches(brand, end, "3G")) {
            AudioContainerSignature.ThreeGp
        } else AudioContainerSignature.Mp4
    }

    private fun detectOggCodec(bytes: ByteArray, start: Int, size: Int): AudioContainerSignature? {
        if (size < OGG_FIXED_HEADER_BYTES || bytes[start + 4] != 0.toByte() || bytes[start + 5].toInt() and OGG_CONTINUED_OR_RESERVED != 0) {
            return null
        }
        val segmentCount = bytes[start + 26].toInt() and 0xff
        if (segmentCount > size - OGG_FIXED_HEADER_BYTES) return null
        val segmentTableEnd = start + OGG_FIXED_HEADER_BYTES + segmentCount

        var packetSize = 0
        for (index in start + OGG_FIXED_HEADER_BYTES until segmentTableEnd) {
            val segmentLength = bytes[index].toInt() and 0xff
            packetSize += segmentLength
            if (packetSize > MAX_OGG_IDENTIFICATION_PACKET_BYTES || packetSize > start + size - segmentTableEnd) return null
            if (segmentLength < 255) {
                val end = segmentTableEnd + packetSize
                return when {
                    bytes.matches(segmentTableEnd, end, "OpusHead") -> AudioContainerSignature.OggOpus
                    bytes.matches(segmentTableEnd, end, "\u0001vorbis") -> AudioContainerSignature.OggVorbis
                    bytes.matches(segmentTableEnd, end, "\u007fFLAC") -> AudioContainerSignature.OggFlac
                    else -> null
                }
            }
        }
        return null
    }

    private fun ByteArray.isPlausibleMpegAudioHeader(start: Int, size: Int): Boolean {
        if (size < 4) return false
        val second = this[start + 1].toInt() and 0xff
        val third = this[start + 2].toInt() and 0xff
        val version = second ushr 3 and 0x3
        val layer = second ushr 1 and 0x3
        val bitrateIndex = third ushr 4 and 0xf
        val sampleRateIndex = third ushr 2 and 0x3
        val emphasis = this[start + 3].toInt() and 0x3
        return version != 1 && layer != 0 && bitrateIndex != 0 && bitrateIndex != 15 &&
            sampleRateIndex != 3 && emphasis != 2
    }

    private fun ByteArray.hasFlacStreamInfo(start: Int, size: Int): Boolean {
        if (size < FLAC_STREAMINFO_BYTES || this[start + 4].toInt() and 0x7f != 0) return false
        val blockLength = ((this[start + 5].toInt() and 0xff) shl 16) or
            ((this[start + 6].toInt() and 0xff) shl 8) or
            (this[start + 7].toInt() and 0xff)
        return blockLength == FLAC_STREAMINFO_DATA_BYTES
    }

    private fun ByteArray.hasValidId3Header(start: Int, size: Int): Boolean {
        if (size < ID3_HEADER_BYTES) return false
        val version = this[start + 3].toInt() and 0xff
        val revision = this[start + 4].toInt() and 0xff
        val flags = this[start + 5].toInt() and 0xff
        val reservedFlags = when (version) {
            2 -> 0x3f
            3 -> 0x1f
            4 -> 0x0f
            else -> return false
        }
        return revision != 0xff && flags and reservedFlags == 0 &&
            (6 until ID3_HEADER_BYTES).all { this[start + it].toInt() and 0x80 == 0 }
    }

    private fun ByteArray.hasPlausibleAdtsHeader(start: Int, size: Int): Boolean {
        if (size < ADTS_HEADER_BYTES) return false
        val second = this[start + 1].toInt() and 0xff
        val third = this[start + 2].toInt() and 0xff
        val fourth = this[start + 3].toInt() and 0xff
        val fifth = this[start + 4].toInt() and 0xff
        val sixth = this[start + 5].toInt() and 0xff
        val headerBytes = if (second and 0x01 == 0) ADTS_HEADER_BYTES_WITH_CRC else ADTS_HEADER_BYTES
        if (size < headerBytes || (third ushr 2 and 0x0f) >= ADTS_RESERVED_SAMPLE_RATE_INDEX) return false
        val frameLength = ((fourth and 0x03) shl 11) or (fifth shl 3) or (sixth ushr 5)
        return frameLength >= headerBytes
    }

    private fun ByteArray.matches(offset: Int, end: Int, value: String): Boolean {
        if (value.length > end - offset) return false
        for (index in value.indices) if (this[offset + index] != value[index].code.toByte()) return false
        return true
    }

    private fun ByteArray.uint32(offset: Int): Long {
        var value = 0L
        for (i in offset until offset + 4) value = (value shl 8) or (this[i].toLong() and 0xff)
        return value
    }

    private const val OGG_FIXED_HEADER_BYTES = 27
    private const val OGG_CONTINUED_OR_RESERVED = 0xf9
    private const val MAX_OGG_IDENTIFICATION_PACKET_BYTES = 4 * 1024
    private const val FLAC_STREAMINFO_BYTES = 42
    private const val FLAC_STREAMINFO_DATA_BYTES = 34
    private const val ID3_HEADER_BYTES = 10
    private const val ADTS_HEADER_BYTES = 7
    private const val ADTS_HEADER_BYTES_WITH_CRC = 9
    private const val ADTS_RESERVED_SAMPLE_RATE_INDEX = 13
}
