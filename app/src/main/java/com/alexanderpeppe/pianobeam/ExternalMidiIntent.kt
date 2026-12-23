package com.alexanderpeppe.pianobeam

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.File

/**
 * Resolves MIDI sources handed to MainActivity from an external caller (e.g. Hermes/Termux).
 *
 * Supported inputs:
 *  - `midi_b64` string extra: a Base64 encoded Standard MIDI File
 *  - `Intent.data` / `clipData` URIs (content:// or file://)
 *
 * Every source is staged into the app cache as `<title>.mid` and handed to the
 * importer through the app's own FileProvider, so the library shows the caller's
 * title instead of a generated name and no storage permission is needed.
 */
object ExternalMidiIntent {
    const val EXTRA_MIDI_BASE64 = "midi_b64"
    const val EXTRA_TITLE = "title"
    const val EXTRA_HANDLED = "external_midi_handled"
    private const val STAGE_DIR = "external"
    private const val STAGE_MAX_AGE_MS = 24L * 60 * 60 * 1000

    data class Source(val uri: Uri, val title: String)

    fun sourcesFrom(context: Context, intent: Intent): List<Source> {
        val requestedTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val sources = mutableListOf<Source>()

        intent.getStringExtra(EXTRA_MIDI_BASE64)?.takeIf { it.isNotBlank() }?.let { encoded ->
            runCatching {
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                require(bytes.size >= 4) { "Empty MIDI payload" }
                sources += stage(context, bytes, requestedTitle.ifEmpty { "Hermes MIDI" })
            }
        }

        val uris = mutableListOf<Uri>()
        intent.data?.let(uris::add)
        intent.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index).uri?.let(uris::add)
            }
        }
        uris.distinct().forEach { uri ->
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Could not open $uri")
                val fallbackTitle = displayName(context, uri) ?: "Imported MIDI"
                sources += stage(context, bytes, requestedTitle.ifEmpty { fallbackTitle })
            }
        }
        return sources
    }

    private fun displayName(context: Context, uri: Uri): String? {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) cursor.getString(nameIndex) else null
            }
        }.getOrNull()
        return queried ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun stage(context: Context, bytes: ByteArray, rawTitle: String): Source {
        val safeTitle = rawTitle
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .replace(Regex("\\.(mid|midi)$", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifEmpty { "Hermes MIDI" }
            .take(80)
        val dir = File(context.cacheDir, STAGE_DIR).apply { mkdirs() }
        val now = System.currentTimeMillis()
        dir.listFiles()?.filter { now - it.lastModified() > STAGE_MAX_AGE_MS }?.forEach { it.delete() }
        val isZipPayload = bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
        val file = File(dir, if (isZipPayload) "$safeTitle.zip" else "$safeTitle.mid")
        file.writeBytes(bytes)
        file.setLastModified(now)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Source(uri, safeTitle)
    }
}
