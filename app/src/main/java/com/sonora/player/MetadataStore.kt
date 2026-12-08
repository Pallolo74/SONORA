package com.sonora.player

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Correzioni ai tag e copertine scaricate. Restano nella memoria dell'app
 * e vengono applicate sopra i dati letti da MediaStore, senza toccare i file audio.
 */
class MetadataStore(context: Context) {

    data class Override(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val year: Int? = null,
        val coverPath: String? = null,
        val albumArtist: String? = null,
        val trackNo: Int? = null,
    )

    private val file = File(context.filesDir, "overrides.json")
    private val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
    private val map = HashMap<Long, Override>()

    init {
        try {
            if (file.exists()) {
                val root = JSONObject(file.readText())
                for (k in root.keys()) {
                    val o = root.getJSONObject(k)
                    map[k.toLong()] = Override(
                        title = o.optString("title").ifEmpty { null },
                        artist = o.optString("artist").ifEmpty { null },
                        album = o.optString("album").ifEmpty { null },
                        year = if (o.has("year")) o.optInt("year") else null,
                        coverPath = o.optString("cover").ifEmpty { null }?.takeIf { File(it).exists() },
                        albumArtist = o.optString("albumArtist").ifEmpty { null },
                        trackNo = if (o.has("trackNo")) o.optInt("trackNo") else null,
                    )
                }
            }
        } catch (_: Exception) {
            map.clear()
        }
    }

    @Synchronized
    fun get(id: Long): Override? = map[id]

    @Synchronized
    fun put(id: Long, value: Override) {
        map[id] = value
    }

    @Synchronized
    fun remove(id: Long) {
        map.remove(id)
    }

    /** Elimina le copertine salvate che nessuna correzione in sospeso usa più. */
    @Synchronized
    fun pruneCovers() {
        val used = map.values.mapNotNull { it.coverPath }.toSet()
        coversDir.listFiles()?.forEach { if (it.absolutePath !in used) it.delete() }
    }

    @Synchronized
    fun save() {
        val root = JSONObject()
        for ((id, o) in map) {
            val j = JSONObject()
            o.title?.let { j.put("title", it) }
            o.artist?.let { j.put("artist", it) }
            o.album?.let { j.put("album", it) }
            o.year?.let { j.put("year", it) }
            o.coverPath?.let { j.put("cover", it) }
            o.albumArtist?.let { j.put("albumArtist", it) }
            o.trackNo?.let { j.put("trackNo", it) }
            root.put(id.toString(), j)
        }
        val tmp = File(file.parentFile, "overrides.json.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file)
    }

    fun saveCover(albumName: String, bytes: ByteArray): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(albumName.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }.take(16)
        val out = File(coversDir, "$name.jpg")
        out.writeBytes(bytes)
        return out
    }
}
