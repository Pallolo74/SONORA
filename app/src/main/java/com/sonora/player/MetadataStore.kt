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
    private val manualFile = File(context.filesDir, "manual.json")
    private val map = HashMap<Long, Override>()

    /**
     * Quello che l'utente ha scritto a mano. Non si cancella mai dopo la scrittura nei file e ha la
     * precedenza su tutto: sui dati di Android, sulla ricerca online e su ogni deduzione dell'app.
     */
    private val manual = HashMap<Long, Override>()

    private fun readFile(f: File, into: HashMap<Long, Override>) {
        try {
            if (!f.exists()) return
            val root = JSONObject(f.readText())
            for (k in root.keys()) {
                val o = root.getJSONObject(k)
                into[k.toLong()] = Override(
                    title = o.optString("title").ifEmpty { null },
                    artist = o.optString("artist").ifEmpty { null },
                    album = o.optString("album").ifEmpty { null },
                    year = if (o.has("year")) o.optInt("year") else null,
                    coverPath = o.optString("cover").ifEmpty { null }?.takeIf { File(it).exists() },
                    albumArtist = o.optString("albumArtist").ifEmpty { null },
                    trackNo = if (o.has("trackNo")) o.optInt("trackNo") else null,
                )
            }
        } catch (_: Exception) {
            into.clear()
        }
    }

    private fun writeFile(f: File, from: Map<Long, Override>) {
        val root = JSONObject()
        for ((id, o) in from) {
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
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(f)
    }

    init {
        readFile(file, map)
        readFile(manualFile, manual)
    }

    /** Rilegge i file dopo un'importazione. */
    @Synchronized
    fun reload() {
        map.clear()
        manual.clear()
        readFile(file, map)
        readFile(manualFile, manual)
    }

    @Synchronized
    fun getManual(id: Long): Override? = manual[id]

    /** Aggiunge alle modifiche a mano di un brano i soli campi indicati (quelli non nulli). */
    @Synchronized
    fun lockManual(id: Long, delta: Override) {
        val old = manual[id] ?: Override()
        val merged = old.copy(
            title = delta.title ?: old.title,
            artist = delta.artist ?: old.artist,
            album = delta.album ?: old.album,
            year = delta.year ?: old.year,
            coverPath = delta.coverPath ?: old.coverPath,
            albumArtist = delta.albumArtist ?: old.albumArtist,
            trackNo = delta.trackNo ?: old.trackNo,
        )
        if (merged != Override()) manual[id] = merged
    }

    @Synchronized
    fun clearManualCover(id: Long) {
        val old = manual[id] ?: return
        val n = old.copy(coverPath = null)
        if (n == Override()) manual.remove(id) else manual[id] = n
    }

    @Synchronized
    fun removeManual(id: Long) {
        manual.remove(id)
    }

    @Synchronized
    fun manualCount(): Int = manual.size

    @Synchronized
    fun clearAllManual() {
        manual.clear()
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
        val used = (map.values + manual.values).mapNotNull { it.coverPath }.toSet()
        coversDir.listFiles()?.forEach { if (it.absolutePath !in used) it.delete() }
    }

    @Synchronized
    fun save() {
        writeFile(file, map)
        writeFile(manualFile, manual)
    }

    fun saveCover(albumName: String, bytes: ByteArray): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(albumName.toByteArray())
        val name = digest.joinToString("") { "%02x".format(it) }.take(16)
        val out = File(coversDir, "$name.jpg")
        out.writeBytes(bytes)
        return out
    }
}
