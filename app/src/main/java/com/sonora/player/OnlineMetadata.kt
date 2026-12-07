package com.sonora.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Ricerca informazioni su MusicBrainz e copertine su Cover Art Archive.
 * Servizi gratuiti e senza chiave. MusicBrainz chiede al massimo una richiesta
 * al secondo e uno User-Agent identificativo.
 */
object OnlineMetadata {
    private const val UA = "Sonora/1.0 (lettore musicale Android personale)"
    private const val MB = "https://musicbrainz.org/ws/2"

    private val gate = Mutex()
    private var lastCall = 0L

    private suspend fun fetch(url: String, rateLimited: Boolean): ByteArray? = withContext(Dispatchers.IO) {
        if (rateLimited) {
            gate.withLock {
                val wait = 1100 - (System.currentTimeMillis() - lastCall)
                if (wait > 0) delay(wait)
                lastCall = System.currentTimeMillis()
            }
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/json, image/*")
            val code = conn.responseCode
            if (code == 404) return@withContext null
            if (code != 200) throw IOException("HTTP $code")
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun lucene(s: String) = s.replace("\\", " ").replace("\"", " ").trim()

    private fun credit(arr: JSONArray?): String {
        if (arr == null) return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val name = o.optString("name").ifEmpty { o.optJSONObject("artist")?.optString("name") ?: "" }
            sb.append(name).append(o.optString("joinphrase"))
        }
        return sb.toString().trim()
    }

    private fun year(date: String?): Int =
        date?.take(4)?.toIntOrNull() ?: 0

    /** Cerca un album per nome ed eventualmente artista. */
    suspend fun searchReleases(album: String, artist: String?): List<Candidate> {
        var q = "release:\"${lucene(album)}\""
        if (!artist.isNullOrBlank()) q += " AND artist:\"${lucene(artist)}\""
        val body = fetch("$MB/release/?query=${enc(q)}&fmt=json&limit=8", true) ?: return emptyList()
        val arr = JSONObject(String(body)).optJSONArray("releases") ?: return emptyList()
        val out = ArrayList<Candidate>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            out.add(
                Candidate(
                    releaseId = r.getString("id"),
                    title = r.optString("title"),
                    artist = credit(r.optJSONArray("artist-credit")),
                    year = year(r.optString("date")),
                    trackCount = r.optInt("track-count"),
                    country = r.optString("country"),
                    recordingTitle = null,
                )
            )
        }
        return out
    }

    /** Cerca un singolo brano e restituisce le uscite in cui compare. */
    suspend fun searchRecordings(title: String, artist: String?): List<Candidate> {
        var q = "recording:\"${lucene(title)}\""
        if (!artist.isNullOrBlank()) q += " AND artist:\"${lucene(artist)}\""
        val body = fetch("$MB/recording/?query=${enc(q)}&fmt=json&limit=8", true) ?: return emptyList()
        val arr = JSONObject(String(body)).optJSONArray("recordings") ?: return emptyList()
        val out = ArrayList<Candidate>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val rels = r.optJSONArray("releases") ?: continue
            if (rels.length() == 0) continue
            val rel = rels.getJSONObject(0)
            out.add(
                Candidate(
                    releaseId = rel.getString("id"),
                    title = rel.optString("title"),
                    artist = credit(r.optJSONArray("artist-credit")),
                    year = year(rel.optString("date")),
                    trackCount = 0,
                    country = rel.optString("country"),
                    recordingTitle = r.optString("title"),
                )
            )
        }
        return out
    }

    suspend fun fetchRelease(releaseId: String): ReleaseDetail {
        val body = fetch("$MB/release/$releaseId?inc=recordings+artist-credits&fmt=json", true)
            ?: throw IOException("Uscita non trovata")
        val r = JSONObject(body.toString(Charsets.UTF_8))
        val tracks = ArrayList<RemoteTrack>()
        val media = r.optJSONArray("media")
        if (media != null) {
            for (i in 0 until media.length()) {
                val med = media.getJSONObject(i)
                val disc = med.optInt("position", i + 1)
                val ts = med.optJSONArray("tracks") ?: continue
                for (j in 0 until ts.length()) {
                    val t = ts.getJSONObject(j)
                    tracks.add(
                        RemoteTrack(
                            disc = disc,
                            number = t.optInt("position", j + 1),
                            title = t.optString("title"),
                            artist = credit(t.optJSONArray("artist-credit")),
                        )
                    )
                }
            }
        }
        return ReleaseDetail(
            title = r.optString("title"),
            artist = credit(r.optJSONArray("artist-credit")),
            year = year(r.optString("date")),
            tracks = tracks,
        )
    }

    /** Copertina frontale a 500 px, oppure null se non esiste. */
    suspend fun fetchCover(releaseId: String): ByteArray? =
        try {
            fetch("https://coverartarchive.org/release/$releaseId/front-500", false)
        } catch (_: IOException) {
            null
        }
}
