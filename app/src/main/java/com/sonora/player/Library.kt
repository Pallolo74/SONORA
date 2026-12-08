package com.sonora.player

import android.content.Context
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

    fun load(context: Context, store: MetadataStore): List<Track> {
        val out = ArrayList<Track>()
        val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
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
            MediaStore.Audio.Media.ALBUM_ARTIST,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 0"
        val sort = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        context.contentResolver.query(m, projection, selection, null, sort)?.use { c ->
            while (c.moveToNext()) {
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

                var titleMissing = title.isBlank() || title == base
                var artistMissing = artist.isBlank() || artist == UNKNOWN
                var albumMissing = album.isBlank() || album == UNKNOWN
                var cover: String? = null
                var albumArtist: String? = c.getString(9)?.takeIf { it.isNotBlank() && it != UNKNOWN }

                val ov = store.get(id)
                if (ov != null) {
                    ov.title?.let { title = it; titleMissing = false }
                    ov.artist?.let { artist = it; artistMissing = false }
                    ov.album?.let { album = it; albumMissing = false }
                    ov.year?.let { year = it }
                    ov.trackNo?.let { trackNo = it }
                    ov.albumArtist?.let { albumArtist = it }
                    cover = ov.coverPath
                }
                if (albumArtist == null && !artistMissing) albumArtist = artist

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

    fun groupAlbums(tracks: List<Track>): List<AlbumGroup> {
        val groups = tracks.groupBy { if (it.albumMissing) "" else it.album.trim().lowercase() }
        return groups.map { (key, list) ->
            val sorted = list.sortedWith(compareBy({ if (it.trackNo == 0) Int.MAX_VALUE else it.trackNo }, { it.title.lowercase() }))
            val artists = sorted.mapNotNull { it.albumArtist }.distinct()
            val artist = when {
                artists.size == 1 -> artists[0]
                artists.size > 1 -> VARIOUS_ARTISTS
                else -> UNKNOWN_ARTIST
            }
            AlbumGroup(key, if (key.isEmpty()) UNKNOWN_ALBUM else sorted.first { !it.albumMissing }.album, artist, sorted)
        }.sortedWith(compareBy({ it.unknown }, { sortKey(it.name) }))
    }
}
