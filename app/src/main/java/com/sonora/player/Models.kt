package com.sonora.player

import android.content.ContentUris
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.io.File

data class Track(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    /** Artista dell'album, o null se sconosciuto. Serve a raggruppare gli album per autore. */
    val albumArtist: String?,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val trackNo: Int,
    val year: Int,
    val coverPath: String?,
    /** Estensione del file (mp3, flac, m4a...), serve per scegliere il formato dei tag. */
    val ext: String,
    val titleMissing: Boolean,
    val artistMissing: Boolean,
    val albumMissing: Boolean,
) {
    val mediaId: String get() = id.toString()
    val needsInfo: Boolean get() = titleMissing || artistMissing || albumMissing

    /** Cosa manca, per mostrarlo accanto al brano. */
    val missingLabel: String
        get() = listOfNotNull(
            if (titleMissing) "titolo" else null,
            if (artistMissing) "artista" else null,
            if (albumMissing) "album" else null,
        ).joinToString(", ")

    fun toMediaItem(): MediaItem {
        val artwork: Uri = if (coverPath != null) {
            Uri.fromFile(File(coverPath))
        } else {
            ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)
        }
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(if (albumMissing) null else album)
            .setArtworkUri(artwork)
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(uri)
            .setMediaMetadata(meta)
            .build()
    }
}

data class AlbumGroup(
    val key: String,
    val name: String,
    val artist: String,
    val tracks: List<Track>,
) {
    val unknown: Boolean get() = key.isEmpty()
    val missingCount: Int get() = tracks.count { it.needsInfo }
}

data class ArtistGroup(
    val key: String,
    val name: String,
    val albums: List<AlbumGroup>,
) {
    val trackCount: Int get() = albums.sumOf { it.tracks.size }
}

/** Un possibile risultato trovato online. */
data class Candidate(
    val releaseId: String,
    val title: String,
    val artist: String,
    val year: Int,
    val trackCount: Int,
    val country: String,
    val recordingTitle: String?,
    /** Fonte del risultato: MusicBrainz, iTunes o Deezer. */
    val source: String = "MusicBrainz",
    /** Indirizzo della copertina, per le fonti che la danno insieme al risultato. */
    val coverUrl: String? = null,
)

data class RemoteTrack(val disc: Int, val number: Int, val title: String, val artist: String)

data class ReleaseDetail(
    val title: String,
    val artist: String,
    val year: Int,
    val tracks: List<RemoteTrack>,
)

/** Stato della finestra "Cerca online". */
data class LookupState(
    val tracks: List<Track>,
    val perTrack: Boolean,
    val query: String,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val candidates: List<Candidate> = emptyList(),
    val error: String? = null,
    /** Dettagli del risultato selezionato, letti prima di applicarlo. */
    val detailFor: Candidate? = null,
    val detail: ReleaseDetail? = null,
    val detailLoading: Boolean = false,
)
