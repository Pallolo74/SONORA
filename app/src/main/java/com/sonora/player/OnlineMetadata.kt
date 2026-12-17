package com.sonora.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
 * Ricerca informazioni su MusicBrainz (con copertine da Cover Art Archive), iTunes e Deezer.
 * Servizi gratuiti e senza chiave. MusicBrainz chiede al massimo una richiesta
 * al secondo e uno User-Agent identificativo.
 */
object OnlineMetadata {
    private const val UA = "Sonora/1.0 (lettore musicale Android personale)"
    private const val MB = "https://musicbrainz.org/ws/2"
    private const val IT = "https://itunes.apple.com"
    private const val DZ = "https://api.deezer.com"
    const val SRC_MB = "MusicBrainz"
    const val SRC_IT = "iTunes"
    const val SRC_DZ = "Deezer"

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

    /** Scarica un indirizzo qualsiasi con le stesse regole delle altre richieste. */
    suspend fun httpGet(url: String): ByteArray? = fetch(url, false)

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
    private suspend fun searchReleasesMb(album: String, artist: String?): List<Candidate> {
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
    private suspend fun searchRecordingsMb(title: String, artist: String?): List<Candidate> {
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

    private suspend fun fetchReleaseMb(releaseId: String): ReleaseDetail {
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

    /** Copertina frontale a 500 px da Cover Art Archive, oppure null se non esiste. */
    private suspend fun fetchCoverMb(releaseId: String): ByteArray? =
        try {
            fetch("https://coverartarchive.org/release/$releaseId/front-500", false)
        } catch (_: IOException) {
            null
        }

    // ---------------------------------------------------------------- iTunes

    private fun bigArt(url: String?): String? =
        url?.takeIf { it.isNotBlank() }?.replace("100x100bb", "1000x1000bb")

    private suspend fun itunesJson(path: String): JSONArray? {
        val body = fetch("$IT/$path", false) ?: return null
        return JSONObject(String(body)).optJSONArray("results")
    }

    private suspend fun searchReleasesIt(album: String, artist: String?): List<Candidate> {
        val term = listOfNotNull(album, artist?.takeIf { it.isNotBlank() }).joinToString(" ")
        val arr = itunesJson("search?term=${enc(term)}&entity=album&media=music&limit=6&country=it") ?: return emptyList()
        val out = ArrayList<Candidate>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val id = r.optLong("collectionId", 0L)
            if (id == 0L) continue
            out.add(
                Candidate(
                    releaseId = id.toString(),
                    title = r.optString("collectionName"),
                    artist = r.optString("artistName"),
                    year = year(r.optString("releaseDate")),
                    trackCount = r.optInt("trackCount"),
                    country = "",
                    recordingTitle = null,
                    source = SRC_IT,
                    coverUrl = bigArt(r.optString("artworkUrl100")),
                )
            )
        }
        return out
    }

    private suspend fun searchRecordingsIt(title: String, artist: String?): List<Candidate> {
        val term = listOfNotNull(title, artist?.takeIf { it.isNotBlank() }).joinToString(" ")
        val arr = itunesJson("search?term=${enc(term)}&entity=song&media=music&limit=6&country=it") ?: return emptyList()
        val out = ArrayList<Candidate>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val id = r.optLong("collectionId", 0L)
            if (id == 0L) continue
            out.add(
                Candidate(
                    releaseId = id.toString(),
                    title = r.optString("collectionName"),
                    artist = r.optString("artistName"),
                    year = year(r.optString("releaseDate")),
                    trackCount = r.optInt("trackCount"),
                    country = "",
                    recordingTitle = r.optString("trackName"),
                    source = SRC_IT,
                    coverUrl = bigArt(r.optString("artworkUrl100")),
                )
            )
        }
        return out
    }

    private suspend fun fetchReleaseIt(id: String): ReleaseDetail {
        val arr = itunesJson("lookup?id=$id&entity=song&country=it") ?: throw IOException("Uscita non trovata")
        var title = ""
        var artist = ""
        var yr = 0
        val tracks = ArrayList<RemoteTrack>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            when {
                r.optString("wrapperType") == "collection" -> {
                    title = r.optString("collectionName")
                    artist = r.optString("artistName")
                    yr = year(r.optString("releaseDate"))
                }
                r.optString("kind") == "song" -> tracks.add(
                    RemoteTrack(
                        disc = r.optInt("discNumber", 1),
                        number = r.optInt("trackNumber", tracks.size + 1),
                        title = r.optString("trackName"),
                        artist = r.optString("artistName"),
                    )
                )
            }
        }
        if (title.isBlank()) throw IOException("Uscita non trovata")
        return ReleaseDetail(title, artist, yr, tracks)
    }

    // ---------------------------------------------------------------- Deezer

    private suspend fun deezerJson(path: String): JSONObject? {
        val body = fetch("$DZ/$path", false) ?: return null
        val o = JSONObject(String(body))
        return if (o.has("error")) null else o
    }

    private suspend fun searchReleasesDz(album: String, artist: String?): List<Candidate> {
        val term = listOfNotNull(album, artist?.takeIf { it.isNotBlank() }).joinToString(" ")
        val arr = deezerJson("search/album?q=${enc(term)}&limit=6")?.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Candidate>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val id = r.optLong("id", 0L)
            if (id == 0L) continue
            out.add(
                Candidate(
                    releaseId = id.toString(),
                    title = r.optString("title"),
                    artist = r.optJSONObject("artist")?.optString("name") ?: "",
                    year = 0,
                    trackCount = r.optInt("nb_tracks"),
                    country = "",
                    recordingTitle = null,
                    source = SRC_DZ,
                    coverUrl = r.optString("cover_xl").ifBlank { null },
                )
            )
        }
        return out
    }

    private suspend fun searchRecordingsDz(title: String, artist: String?): List<Candidate> {
        val term = listOfNotNull(title, artist?.takeIf { it.isNotBlank() }).joinToString(" ")
        val arr = deezerJson("search/track?q=${enc(term)}&limit=6")?.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Candidate>()
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val alb = r.optJSONObject("album") ?: continue
            val id = alb.optLong("id", 0L)
            if (id == 0L) continue
            out.add(
                Candidate(
                    releaseId = id.toString(),
                    title = alb.optString("title"),
                    artist = r.optJSONObject("artist")?.optString("name") ?: "",
                    year = 0,
                    trackCount = 0,
                    country = "",
                    recordingTitle = r.optString("title"),
                    source = SRC_DZ,
                    coverUrl = alb.optString("cover_xl").ifBlank { null },
                )
            )
        }
        return out
    }

    private suspend fun fetchReleaseDz(id: String): ReleaseDetail {
        val meta = deezerJson("album/$id") ?: throw IOException("Uscita non trovata")
        val list = deezerJson("album/$id/tracks?limit=200")?.optJSONArray("data")
        val tracks = ArrayList<RemoteTrack>()
        if (list != null) {
            for (i in 0 until list.length()) {
                val t = list.getJSONObject(i)
                tracks.add(
                    RemoteTrack(
                        disc = t.optInt("disk_number", 1).coerceAtLeast(1),
                        number = t.optInt("track_position", 0).takeIf { it > 0 } ?: (i + 1),
                        title = t.optString("title"),
                        artist = t.optJSONObject("artist")?.optString("name") ?: "",
                    )
                )
            }
        }
        return ReleaseDetail(
            title = meta.optString("title"),
            artist = meta.optJSONObject("artist")?.optString("name") ?: "",
            year = year(meta.optString("release_date")),
            tracks = tracks,
        )
    }

    // ---------------------------------------------------------------- insieme delle fonti

    private suspend fun <T> safe(block: suspend () -> List<T>): Result<List<T>> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private suspend fun merge(parts: List<Result<List<Candidate>>>): List<Candidate> {
        if (parts.all { it.isFailure }) throw IOException("Nessuna fonte raggiungibile")
        return parts.flatMap { it.getOrDefault(emptyList()) }
    }

    /** Cerca un album su tutte le fonti. I risultati sono nell'ordine MusicBrainz, iTunes, Deezer. */
    suspend fun searchReleases(album: String, artist: String?): List<Candidate> = coroutineScope {
        merge(
            listOf(
                async { safe { searchReleasesMb(album, artist) } },
                async { safe { searchReleasesIt(album, artist) } },
                async { safe { searchReleasesDz(album, artist) } },
            ).awaitAll()
        )
    }

    /** Cerca un singolo brano su tutte le fonti e restituisce le uscite in cui compare. */
    suspend fun searchRecordings(title: String, artist: String?): List<Candidate> = coroutineScope {
        merge(
            listOf(
                async { safe { searchRecordingsMb(title, artist) } },
                async { safe { searchRecordingsIt(title, artist) } },
                async { safe { searchRecordingsDz(title, artist) } },
            ).awaitAll()
        )
    }

    suspend fun fetchRelease(c: Candidate): ReleaseDetail = when (c.source) {
        SRC_IT -> fetchReleaseIt(c.releaseId)
        SRC_DZ -> fetchReleaseDz(c.releaseId)
        else -> fetchReleaseMb(c.releaseId)
    }

    private suspend fun download(url: String?): ByteArray? =
        if (url == null) null else try {
            fetch(url, false)
        } catch (_: IOException) {
            null
        }

    private fun same(a: String, b: String): Boolean {
        val x = a.lowercase().filter { it.isLetterOrDigit() }
        val y = b.lowercase().filter { it.isLetterOrDigit() }
        return x.isNotEmpty() && y.isNotEmpty() && (x.contains(y) || y.contains(x))
    }

    /**
     * Copertina del risultato scelto. Per MusicBrainz, se Cover Art Archive non ne ha,
     * si prova con iTunes ma solo se l'album trovato ha lo stesso nome.
     */
    suspend fun fetchCover(c: Candidate): ByteArray? {
        if (c.source != SRC_MB) return download(c.coverUrl)
        fetchCoverMb(c.releaseId)?.let { return it }
        return try {
            searchReleasesIt(c.title, c.artist.ifBlank { null })
                .firstOrNull { same(it.title, c.title) }
                ?.let { download(it.coverUrl) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
