package elovaire.music.droidbeauty.app.data.playback

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi

// Playback uses framework volume, ducking and fades. A bit-perfect mixer can bypass
// those controls, so only request an exact format that retains normal mixer behavior.
@RequiresApi(34)
internal fun selectUsbMixer(
    key: DirectPlaybackEvaluationKey,
    supported: List<AudioMixerAttributes>,
): AudioMixerAttributes? {
    if (key.routeDeviceId == null || key.routeType?.isEligibleUsbOutputType() != true || key.effectsActive) return null
    return supported.firstOrNull { candidate ->
        candidate.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT &&
            candidate.format.encoding == key.encoding &&
            candidate.format.channelMask == key.channelMask &&
            candidate.format.sampleRate == key.sampleRate
    }
}

// A fixed-rate stereo DAC already carries PCM16 at its only rate. Pinning
// a 16-bit mixer can unnecessarily downgrade a wider default USB output and
// force two stream reopens when the next source rate is unsupported.
internal fun DirectPlaybackEvaluationKey.needsUsbMixerPreference(rates: IntArray): Boolean =
    encoding != AudioFormat.ENCODING_PCM_16BIT || channelMask != AudioFormat.CHANNEL_OUT_STEREO ||
        channelCount != 2 || rates.singleOrNull() != sampleRate

/** Main-looper owner of one preference for the currently routed media output. */
@RequiresApi(34)
internal class UsbMixerPreference(
    private val manager: AudioManager,
    private val attributes: AudioAttributes,
) {
    private var attempted: DirectPlaybackEvaluationKey? = null
    private var ownedDevice: AudioDeviceInfo? = null
    private var requested: AudioMixerAttributes? = null
    private var listener: AudioManager.OnPreferredMixerAttributesChangedListener? = null

    fun update(device: AudioDeviceInfo?, key: DirectPlaybackEvaluationKey?) {
        if (device == null || key == null || device.id != key.routeDeviceId) {
            clear()
            return
        }
        if (key == attempted) return
        if (ownedDevice?.id != device.id) clear()

        // Clearing first can reopen the default mixer between two native rates.
        // Keep the listener and replace only a preference that still belongs to us.
        var applied = false
        access {
            if (!key.needsUsbMixerPreference(device.sampleRates)) return@access
            val current = manager.getPreferredMixerAttributes(attributes, device)
            if (current != requested) {
                forget()
                return@access
            }
            val choice = selectUsbMixer(key, manager.getSupportedMixerAttributes(device)) ?: return@access
            if (listener == null) observePreference()
            if (current == choice || manager.setPreferredMixerAttributes(attributes, device, choice)) {
                ownedDevice = device
                requested = choice
                applied = true
            }
        }
        // Never leave an old rate pinned after a rejected or unsupported change.
        if (!applied) clear()
        attempted = key
    }

    private fun observePreference() {
        val handler = Handler(Looper.getMainLooper())
        val observer = AudioManager.OnPreferredMixerAttributesChangedListener { changed, route, _ ->
            if (attributes == changed && ownedDevice?.id == route.id) {
                access {
                    if (manager.getPreferredMixerAttributes(attributes, route) != requested) forget()
                }
            }
        }
        manager.addOnPreferredMixerAttributesChangedListener({ handler.post(it) }, observer)
        listener = observer
    }

    fun clear() {
        attempted = null
        val device = ownedDevice ?: return forget()
        try {
            access {
                if (manager.getPreferredMixerAttributes(attributes, device) == requested) {
                    if (!manager.clearPreferredMixerAttributes(attributes, device)) {
                        Log.w(TAG, "USB mixer preference could not be cleared")
                    }
                }
            }
        } finally {
            forget()
        }
    }

    private fun forget() {
        ownedDevice = null
        requested = null
        val observer = listener ?: return
        listener = null
        access { manager.removeOnPreferredMixerAttributesChangedListener(observer) }
    }

    private inline fun access(operation: () -> Unit) {
        try {
            operation()
        } catch (_: IllegalArgumentException) {
            Log.w(TAG, "USB mixer route or format unavailable")
        } catch (_: SecurityException) {
            Log.w(TAG, "USB mixer access denied")
        } catch (_: IllegalStateException) {
            Log.w(TAG, "USB mixer service unavailable")
        }
    }

    private companion object {
        const val TAG = "UsbMixerPreference"
    }
}
