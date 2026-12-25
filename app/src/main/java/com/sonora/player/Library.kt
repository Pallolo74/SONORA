package com.sonora.player

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.text.Normalizer

object Library {
    private const val UNKNOWN = "<unknown>"
    const val UNKNOWN_ARTIST = "Artista sconosciuto"
    const val UNKNOWN_ALBUM = "Senza album"
    const val VARIOUS_ARTISTS = "Artisti vari"

    private val MARKS = Regex("\\p{M}+")

    /** Chiave di ordinamento senza accenti né maiuscole: "È" si ordina come "e". */
    fun sortKey(s: String): String =
        MARKS.replace(Normalizer.normalize(s.trim(), Normalizer.Form.NFD), "").lowercase()

    /** Lettera dell'indice laterale: A-Z, oppure # per numeri e simboli. */
    fun indexLetter(s: String): Char {
        val c = sortKey(s).firstOrNull() ?: return '#'
        return if (c in 'a'..'z') c.uppercaseChar() else '#'
    }

    /** Raggruppa gli album per autore. Gli album con artisti diversi finiscono in "Artisti vari". */
    fun groupArtists(albums: List<AlbumGroup>): List<ArtistGroup> {
        return albums.groupBy { it.artist.trim().lowercase() }
            .map { (key, list) ->
                ArtistGroup(key, list.first().artist, list.sortedBy { sortKey(it.name) })
            }
            .sortedWith(
                compareBy(
                    { it.name == UNKNOWN_ARTIST || it.name == VARIOUS_ARTISTS },
                    { sortKey(it.name) },
                )
            )
    }

    private const val PREFS = "sonora"
    private const val KEY_EXCLUDED = "excludedFolders"

    /** Cartelle (e sottocartelle) escluse dalla libreria, come percorsi relativi che finiscono con "/". */
    fun excluded(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_EXCLUDED, emptySet())?.toSet() ?: emptySet()

    fun setExcluded(context: Context, folders: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_EXCLUDED, folders).apply()
    }

    /** Tutte le cartelle con audio musicale, anche quelle escluse, con il numero di brani di ciascuna. */
    fun folders(context: Context): Map<String, Int> {
        val out = HashMap<String, Int>()
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 0"
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media.RELATIVE_PATH),
            selection, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val p = c.getString(0) ?: ""
                if (p.isNotEmpty()) out[p] = (out[p] ?: 0) + 1
            }
        }
        return out
    }

    fun load(context: Context, store: MetadataStore): List<Track> {
        val out = ArrayList<Track>()
        val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val hasAlbumArtist = Build.VERSION.SDK_INT >= 30
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DISPLAY_NAME,
            // La colonna dell'artista dell'album esiste solo da Android 11: prima si deduce dai brani.
            if (hasAlbumArtist) MediaStore.Audio.Media.ALBUM_ARTIST else MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 0"
        val skipFolders = excluded(context)
        val sort = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        context.contentResolver.query(m, projection, selection, null, sort)?.use { c ->
            while (c.moveToNext()) {
                val folder = c.getString(10) ?: ""
                if (skipFolders.any { folder.startsWith(it) }) continue
                val id = c.getLong(0)
                var title = c.getString(1) ?: ""
                var artist = c.getString(2) ?: ""
                var album = c.getString(3) ?: ""
                val albumId = c.getLong(4)
                val duration = c.getLong(5)
                var trackNo = c.getInt(6) % 1000
                var year = c.getInt(7)
                val display = c.getString(8) ?: ""
                val base = display.substringBeforeLast('.')
                val ext = if (display.contains('.')) display.substringAfterLast('.').lowercase() else ""

                val titleBlank = title.isBlank()
                val titleIsFileName = title == base
                var titleMissing = false
                var artistMissing = artist.isBlank() || artist == UNKNOWN
                var albumMissing = album.isBlank() || album == UNKNOWN
                var cover: String? = null
                var albumArtist: String? = if (hasAlbumArtist) c.getString(9)?.takeIf { it.isNotBlank() && it != UNKNOWN } else null

                var titleFromOverride = false
                fun applyOv(o: MetadataStore.Override) {
                    o.title?.let { title = it; titleFromOverride = true }
                    o.artist?.let { artist = it; artistMissing = false }
                    o.album?.let { album = it; albumMissing = false }
                    o.year?.let { year = it }
                    o.trackNo?.let { trackNo = it }
                    o.albumArtist?.let { albumArtist = it }
                }
                val ov = store.get(id)
                if (ov != null) {
                    applyOv(ov)
                    cover = ov.coverPath
                }
                // Le modifiche fatte a mano hanno sempre l'ultima parola.
                val mn = store.getManual(id)
                if (mn != null) {
                    applyOv(mn)
                    mn.coverPath?.let { cover = it }
                }

                // Un titolo uguale al nome del file conta come mancante solo se mancano anche artista o album:
                // molti file sono nominati esattamente come il brano.
                titleMissing = !titleFromOverride && (titleBlank || (titleIsFileName && (artistMissing || albumMissing)))
                if (titleMissing) title = base.replace('_', ' ').ifBlank { "Brano senza titolo" }
                if (artistMissing) artist = UNKNOWN_ARTIST
                if (albumMissing) album = UNKNOWN_ALBUM

                out.add(
                    Track(
                        id = id,
                        uri = android.content.ContentUris.withAppendedId(m, id),
                        title = title,
                        artist = artist,
                        albumArtist = albumArtist,
                        album = album,
                        albumId = albumId,
                        durationMs = duration,
                        trackNo = trackNo,
                        year = year,
                        coverPath = cover,
                        ext = ext,
                        titleMissing = titleMissing,
                        artistMissing = artistMissing,
                        albumMissing = albumMissing,
                    )
                )
            }
        }
        out.sortBy { sortKey(it.title) }
        return out
    }

    private val GUEST = Regex("""\s*[(\[]?\s*\b(feat|ft|featuring)\b\.?.*$""", RegexOption.IGNORE_CASE)
    private val SEPARATORS = Regex("""\s*(?:,|;|/|&|\sx\s|\se\s|\sand\s|\svs\.?\s)\s*""", RegexOption.IGNORE_CASE)

    /** Artista senza gli ospiti: "Mina feat. Celentano" diventa "Mina". */
    fun mainArtist(s: String): String = GUEST.replace(s.trim(), "").trim().ifEmpty { s.trim() }

    /** Chiave per riconoscere lo stesso artista principale anche quando cambiano gli ospiti. */
    private fun artistKey(s: String): String = sortKey(SEPARATORS.split(mainArtist(s)).first())

    /**
     * Artista dell'album. Se i file (o l'utente) lo indicano, vale quello, qualunque siano gli
     * ospiti nei singoli brani. Altrimenti si deduce dall'artista principale dei brani; "Artisti vari"
     * solo se nessun artista compare in almeno metà dei brani.
     */
    fun albumArtistOf(tracks: List<Track>): String {
        val explicit = tracks.mapNotNull { it.albumArtist }
        if (explicit.isNotEmpty()) {
            return explicit.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
        }
        val known = tracks.filter { !it.artistMissing }
        if (known.isEmpty()) return UNKNOWN_ARTIST
        val byKey = known.groupBy { artistKey(it.artist) }
        val top = byKey.maxByOrNull { it.value.size }!!
        if (top.value.size * 2 < known.size) return VARIOUS_ARTISTS
        return top.value.map { mainArtist(it.artist) }.minByOrNull { it.length }!!
    }

    fun groupAlbums(tracks: List<Track>): List<AlbumGroup> {
        val groups = tracks.groupBy { if (it.albumMissing) "" else it.album.trim().lowercase() }
        return groups.map { (key, list) ->
            val sorted = list.sortedWith(compareBy({ if (it.trackNo == 0) Int.MAX_VALUE else it.trackNo }, { it.title.lowercase() }))
            val artist = albumArtistOf(sorted)
            AlbumGroup(key, if (key.isEmpty()) UNKNOWN_ALBUM else sorted.first { !it.albumMissing }.album, artist, sorted)
        }.sortedWith(compareBy({ it.unknown }, { sortKey(it.name) }))
    }
}
