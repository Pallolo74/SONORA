package com.sonora.player

import android.content.Context
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** Una voce di playlist: l'identificativo del brano in Android, più i dati per ritrovarlo se l'identificativo cambia. */
data class PlaylistItem(val id: Long, val title: String, val artist: String, val durationMs: Long)

data class Playlist(val id: String, val name: String, val items: List<PlaylistItem>)

/** Le playlist stanno in un file dell'app (playlists.json) e si possono esportare come M3U. */
object PlaylistStore {

    private fun file(ctx: Context) = File(ctx.filesDir, "playlists.json")

    fun parse(text: String): List<Playlist> {
        val out = ArrayList<Playlist>()
        try {
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val items = ArrayList<PlaylistItem>()
                val ja = o.optJSONArray("items") ?: JSONArray()
                for (k in 0 until ja.length()) {
                    val e = ja.getJSONObject(k)
                    items.add(PlaylistItem(e.optLong("id"), e.optString("title"), e.optString("artist"), e.optLong("duration")))
                }
                out.add(Playlist(o.getString("id"), o.optString("name"), items))
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun toJson(list: List<Playlist>): String {
        val arr = JSONArray()
        for (p in list) {
            val items = JSONArray()
            for (it in p.items) {
                items.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("artist", it.artist)
                        .put("duration", it.durationMs),
                )
            }
            arr.put(JSONObject().put("id", p.id).put("name", p.name).put("items", items))
        }
        return arr.toString()
    }

    fun load(ctx: Context): List<Playlist> = try {
        val f = file(ctx)
        if (f.exists()) parse(f.readText()) else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    @Synchronized
    fun save(ctx: Context, list: List<Playlist>) {
        val f = file(ctx)
        val tmp = File(f.parentFile, "playlists.json.tmp")
        tmp.writeText(toJson(list))
        tmp.renameTo(f)
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** Per ogni voce della playlist, il brano trovato nella libreria oppure null se non c'è più. */
    fun resolve(p: Playlist, tracks: List<Track>, byId: Map<Long, Track>): List<Track?> = p.items.map { item ->
        byId[item.id] ?: tracks.firstOrNull { t ->
            norm(t.title) == norm(item.title) && norm(t.artist) == norm(item.artist) &&
                abs(t.durationMs - item.durationMs) < 3000
        }
    }

    /** Testo di un file M3U con i percorsi dei brani trovati. */
    fun toM3u(ctx: Context, p: Playlist, found: List<Track>): String {
        val paths = HashMap<Long, String>()
        for (chunk in found.map { it.id }.chunked(500)) {
            @Suppress("DEPRECATION")
            ctx.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA),
                "${MediaStore.Audio.Media._ID} IN (${chunk.joinToString(",")})",
                null, null,
            )?.use { c ->
                while (c.moveToNext()) c.getString(1)?.let { paths[c.getLong(0)] = it }
            }
        }
        val sb = StringBuilder("#EXTM3U\n#PLAYLIST:${p.name}\n")
        for (t in found) {
            sb.append("#EXTINF:").append(t.durationMs / 1000).append(',').append(t.artist).append(" - ").append(t.title).append('\n')
            sb.append(paths[t.id] ?: "${t.title}.${t.ext}").append('\n')
        }
        return sb.toString()
    }

    /** Legge un file M3U e restituisce i brani della libreria che riconosce, nell'ordine del file. */
    fun parseM3u(ctx: Context, text: String, tracks: List<Track>): List<Track> {
        val pathToId = HashMap<String, Long>()
        val nameToId = HashMap<String, Long>()
        @Suppress("DEPRECATION")
        ctx.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val path = c.getString(1)?.replace('\\', '/')?.lowercase() ?: continue
                val id = c.getLong(0)
                pathToId[path] = id
                nameToId[path.substringAfterLast('/')] = id
            }
        }
        val byId = tracks.associateBy { it.id }
        val out = ArrayList<Track>()
        val seen = HashSet<Long>()
        var info: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF")) {
                info = line.substringAfter(',', "")
                continue
            }
            if (line.startsWith("#")) continue
            val low = line.replace('\\', '/').lowercase()
            val id = pathToId[low] ?: nameToId[low.substringAfterLast('/')]
            var t = id?.let { byId[it] }
            if (t == null && !info.isNullOrBlank()) {
                val want = norm(info)
                t = tracks.firstOrNull { norm("${it.artist} - ${it.title}") == want || norm(it.title) == want }
            }
            info = null
            if (t != null && seen.add(t.id)) out.add(t)
        }
        return out
    }
}
