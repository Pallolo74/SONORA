package com.sonora.player

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.provider.MediaStore
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.id3.valuepair.TextEncoding
import org.jaudiotagger.tag.images.AndroidArtwork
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

    init {
        // Nei tag ID3 le lettere accentate andavano scritte in ISO-8859-1 e Android, al momento
        // di rileggerle, indovinava un'altra codifica: "Guè" diventava "Guč". Con UTF-8 (ID3v2.4)
        // e UTF-16 (ID3v2.3) la codifica è dichiarata nel file e non si indovina più nulla.
        TagOptionSingleton.getInstance().apply {
            setId3v1Save(false)
            setId3v23DefaultTextEncoding(TextEncoding.UTF_16)
            setId3v24DefaultTextEncoding(TextEncoding.UTF_8)
            setResetTextEncodingForExistingFrames(true)
        }
    }

    /** Formati che la libreria sa leggere e scrivere con tutti i campi. */
    private val SUPPORTED = setOf("mp3", "flac", "m4a", "m4b", "mp4", "ogg", "oga", "wma")

    class UnsupportedFormat(ext: String) : Exception("formato .$ext non supportato")

    fun isSupported(ext: String) = ext.lowercase().ifBlank { "mp3" } in SUPPORTED

    /**
     * Copertina con dimensioni già note: la versione Android della libreria non sa leggerle
     * dall'immagine e, per FLAC e OGG, senza di esse la scrittura fallisce.
     */
    private class SizedArtwork(private val w: Int, private val h: Int) : AndroidArtwork() {
        override fun setImageFromData(): Boolean {
            setWidth(w)
            setHeight(h)
            return true
        }
    }

    /** Restituisce il percorso del file se è stato scritto, altrimenti lancia un'eccezione. */
    fun write(context: Context, t: Track, ov: MetadataStore.Override): String? {
        val resolver = context.contentResolver
        val ext = t.ext.ifBlank { "mp3" }.lowercase()
        if (!isSupported(ext)) throw UnsupportedFormat(ext)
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
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("immagine non valida")
                val art = SizedArtwork(bounds.outWidth, bounds.outHeight)
                art.setBinaryData(bytes)
                art.setMimeType(if (bytes.size > 3 && bytes[0] == 0x89.toByte()) "image/png" else "image/jpeg")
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
