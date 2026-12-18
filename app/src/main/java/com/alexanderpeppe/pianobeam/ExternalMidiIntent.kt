package com.alexanderpeppe.pianobeam

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import java.io.File

/**
 * Resolves MIDI sources handed to MainActivity from an external caller.
 *
 * Supported inputs:
 *  - `Intent.data` / `clipData` URIs (content:// or file://)
 *  - `midi_b64` string extra: a Base64 encoded Standard MIDI File. The bytes are
 *    written to the app cache and imported from there, so callers without a
 *    shared storage permission (e.g. Termux) can still hand over a song.
 */
object ExternalMidiIntent {
    const val EXTRA_MIDI_BASE64 = "midi_b64"
    const val EXTRA_TITLE = "title"
    const val EXTRA_HANDLED = "external_midi_handled"

    fun urisFrom(context: Context, intent: Intent): List<Uri> {
        val uris = mutableListOf<Uri>()
        intent.data?.let(uris::add)
        intent.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index).uri?.let(uris::add)
            }
        }
        intent.getStringExtra(EXTRA_MIDI_BASE64)?.takeIf { it.isNotBlank() }?.let { encoded ->
            runCatching {
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                require(bytes.size >= 4) { "Empty MIDI payload" }
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                    .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                    .trim()
                    .ifEmpty { "Hermes MIDI" }
                val file = File(context.cacheDir, "${System.currentTimeMillis()}_$title.mid")
                file.writeBytes(bytes)
                uris += Uri.fromFile(file)
            }
        }
        return uris.distinct()
    }
}
