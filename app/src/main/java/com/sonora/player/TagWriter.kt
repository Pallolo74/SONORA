package com.sonora.player

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory
import java.io.File
import java.io.IOException

/**
 * Scrive nel file audio i dati di una correzione: titolo, artista, album, artista dell'album,
 * anno, numero del brano e copertina.
 *
 * Il file viene copiato nella cache, modificato lì e, solo se tutto è andato bene, riscritto
 * nella posizione originale. Serve il permesso di scrittura concesso da Android
 * (MediaStore.createWriteRequest) per questo brano.
 */
object TagWriter {

    /** Restituisce il percorso del file se è stato scritto, altrimenti lancia un'eccezione. */
    fun write(context: Context, t: Track, ov: MetadataStore.Override): String? {
        val resolver = context.contentResolver
        val ext = t.ext.ifBlank { "mp3" }
        val tmp = File(context.cacheDir, "tagwrite_${t.id}.$ext")
        try {
            val input = resolver.openInputStream(t.uri) ?: throw IOException("File non leggibile")
            input.use { src -> tmp.outputStream().use { dst -> src.copyTo(dst) } }
            if (tmp.length() == 0L) throw IOException("File vuoto")

            val audio = AudioFileIO.read(tmp)
            val tag = audio.tagOrCreateAndSetDefault

            ov.title?.let { tag.setField(FieldKey.TITLE, it) }
            ov.artist?.let { tag.setField(FieldKey.ARTIST, it) }
            ov.album?.let { tag.setField(FieldKey.ALBUM, it) }
            ov.albumArtist?.let { tag.setField(FieldKey.ALBUM_ARTIST, it) }
            ov.year?.let { tag.setField(FieldKey.YEAR, it.toString()) }
            ov.trackNo?.let { tag.setField(FieldKey.TRACK, it.toString()) }

            ov.coverPath?.let { path ->
                val bytes = File(path).readBytes()
                val art = ArtworkFactory.getNew()
                art.setBinaryData(bytes)
                art.setMimeType("image/jpeg")
                art.setPictureType(3) // 3 = copertina frontale
                try {
                    tag.deleteArtworkField()
                } catch (_: Exception) {
                    // nessuna copertina precedente
                }
                tag.setField(art)
            }
            audio.commit()
            if (tmp.length() == 0L) throw IOException("Scrittura dei tag non riuscita")

            val output = resolver.openOutputStream(t.uri, "wt") ?: throw IOException("File non scrivibile")
            output.use { dst -> tmp.inputStream().use { src -> src.copyTo(dst) } }

            // Aggiorna subito la libreria di Android, senza aspettare la scansione.
            try {
                val cv = ContentValues()
                ov.title?.let { cv.put(MediaStore.Audio.Media.TITLE, it) }
                ov.artist?.let { cv.put(MediaStore.Audio.Media.ARTIST, it) }
                ov.album?.let { cv.put(MediaStore.Audio.Media.ALBUM, it) }
                ov.year?.let { cv.put(MediaStore.Audio.Media.YEAR, it) }
                ov.trackNo?.let { cv.put(MediaStore.Audio.Media.TRACK, it) }
                if (cv.size() > 0) resolver.update(t.uri, cv, null, null)
            } catch (_: Exception) {
                // la scansione successiva aggiornerà comunque i dati
            }

            return try {
                resolver.query(t.uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            } catch (_: Exception) {
                null
            }
        } finally {
            tmp.delete()
        }
    }
}
