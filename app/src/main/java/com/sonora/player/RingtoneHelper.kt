package com.sonora.player

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Environment
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import java.io.IOException

/** Usa un brano come suoneria o come suono di sveglia. */
object RingtoneHelper {

    enum class Kind(val folder: String, val type: Int) {
        RINGTONE(Environment.DIRECTORY_RINGTONES, RingtoneManager.TYPE_RINGTONE),
        ALARM(Environment.DIRECTORY_ALARMS, RingtoneManager.TYPE_ALARM),
    }

    /** Il permesso speciale "Modifica le impostazioni di sistema". */
    fun canWriteSettings(context: Context): Boolean = Settings.System.canWrite(context)

    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))

    private fun mimeOf(ext: String) = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a", "m4b", "mp4" -> "audio/mp4"
        "aac" -> "audio/aac"
        "flac" -> "audio/flac"
        "wav" -> "audio/x-wav"
        "ogg", "oga", "opus" -> "audio/ogg"
        "wma" -> "audio/x-ms-wma"
        else -> "audio/mpeg"
    }

    private fun cleanName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * Copia il brano nella cartella Suonerie o Sveglie del telefono, dove Android
     * accetta di usarlo, e restituisce il suo indirizzo. Se la copia c'è già la riusa.
     * Il file non compare nella libreria musicale di Sonora.
     */
    fun install(context: Context, t: Track, kind: Kind): Uri {
        val resolver = context.contentResolver
        val ext = t.ext.ifBlank { "mp3" }.lowercase()
        val base = cleanName(t.title).ifBlank { "Brano" }
        val artist = if (t.artistMissing) "" else cleanName(t.artist)
        val name = (if (artist.isNotEmpty()) "$base - $artist" else base) + ".$ext"
        val relative = kind.folder + "/"
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
            arrayOf(name, relative),
            null,
        )?.use { c ->
            if (c.moveToFirst()) return ContentUris.withAppendedId(collection, c.getLong(0))
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(ext))
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.Audio.Media.TITLE, t.title)
            if (artist.isNotEmpty()) put(MediaStore.Audio.Media.ARTIST, t.artist)
            put(MediaStore.Audio.Media.IS_MUSIC, 0)
            when (kind) {
                Kind.RINGTONE -> put(MediaStore.Audio.Media.IS_RINGTONE, 1)
                Kind.ALARM -> put(MediaStore.Audio.Media.IS_ALARM, 1)
            }
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Impossibile creare il file")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("File non scrivibile")
            val input = resolver.openInputStream(t.uri) ?: throw IOException("File non leggibile")
            out.use { dst -> input.use { src -> src.copyTo(dst) } }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            throw e
        }
        return uri
    }

    /** Imposta il brano come suono predefinito. Richiede il permesso sulle impostazioni di sistema. */
    fun setDefault(context: Context, kind: Kind, uri: Uri) {
        RingtoneManager.setActualDefaultRingtoneUri(context, kind.type, uri)
    }

    /** Richiesta all'app Orologio di creare una sveglia con questo suono. */
    fun alarmIntent(uri: Uri, hour: Int, minute: Int, label: String): Intent =
        Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_RINGTONE, uri.toString())
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
