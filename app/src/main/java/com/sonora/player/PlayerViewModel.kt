package com.sonora.player

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val store = MetadataStore(app)
    private var controller: MediaController? = null
    private var index: Map<String, Track> = emptyMap()

    var tracks by mutableStateOf<List<Track>>(emptyList()); private set
    var albums by mutableStateOf<List<AlbumGroup>>(emptyList()); private set
    var artists by mutableStateOf<List<ArtistGroup>>(emptyList()); private set
    var loading by mutableStateOf(false); private set

    var currentTrack by mutableStateOf<Track?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var shuffle by mutableStateOf(false); private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF); private set
    var positionMs by mutableLongStateOf(0L); private set
    var durationMs by mutableLongStateOf(0L); private set

    var lookup by mutableStateOf<LookupState?>(null); private set
    var notice by mutableStateOf<String?>(null)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    init {
        val ctx = getApplication<Application>()
        val token = SessionToken(ctx, ComponentName(ctx, MusicService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            try {
                val c = future.get()
                controller = c
                c.addListener(listener)
                refresh()
            } catch (_: Exception) {
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    override fun onCleared() {
        controller?.release()
        controller = null
    }

    // ---------- libreria ----------

    fun loadLibrary() {
        viewModelScope.launch {
            loading = true
            reloadNow()
            loading = false
        }
    }

    private suspend fun reloadNow() {
        val ctx = getApplication<Application>()
        val list = withContext(Dispatchers.IO) { Library.load(ctx, store) }
        val groups = withContext(Dispatchers.Default) { Library.groupAlbums(list) }
        val byArtist = withContext(Dispatchers.Default) { Library.groupArtists(groups) }
        index = list.associateBy { it.mediaId }
        tracks = list
        albums = groups
        artists = byArtist
        refresh()
    }

    // ---------- riproduzione ----------

    private fun refresh() {
        val c = controller ?: return
        currentTrack = c.currentMediaItem?.mediaId?.let { index[it] }
        isPlaying = c.isPlaying
        shuffle = c.shuffleModeEnabled
        repeatMode = c.repeatMode
        durationMs = c.duration.coerceAtLeast(0L)
        positionMs = c.currentPosition.coerceAtLeast(0L)
    }

    fun updatePosition() {
        val c = controller ?: return
        positionMs = c.currentPosition.coerceAtLeast(0L)
        durationMs = c.duration.coerceAtLeast(0L)
    }

    fun playFrom(list: List<Track>, startIndex: Int) {
        val c = controller ?: return
        if (startIndex !in list.indices) return
        c.setMediaItems(list.map { it.toMediaItem() }, startIndex, 0L)
        c.prepare()
        c.play()
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            if (tracks.isNotEmpty()) playFrom(tracks, 0)
            return
        }
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() { controller?.seekToNextMediaItem() }

    fun previous() {
        val c = controller ?: return
        if (c.currentPosition > 3000) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun seekToFraction(f: Float) {
        val c = controller ?: return
        val d = c.duration
        if (d > 0) c.seekTo((d * f.coerceIn(0f, 1f)).toLong())
        updatePosition()
    }

    // ---------- modifica manuale ----------

    private fun readImageAsJpeg(uri: Uri): ByteArray? {
        val resolver = getApplication<Application>().contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 1400 || bounds.outHeight / sample > 1400) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bmp.recycle()
        return out.toByteArray()
    }

    /** Copertina attuale di un brano come JPEG, sia essa scaricata, manuale o incorporata nel file. */
    private fun coverBytesOf(t: Track): ByteArray? {
        t.coverPath?.let { p -> File(p).takeIf { it.exists() }?.let { return it.readBytes() } }
        val bmp = CoverCache.load(getApplication<Application>(), t, 800) ?: return null
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }

    /**
     * Modifica a mano un album: nome, artista, anno e copertina, per tutti i suoi brani.
     * onDone riceve la nuova chiave dell'album, per restare sulla sua pagina.
     */
    fun editAlbum(
        target: List<Track>,
        name: String,
        artist: String,
        year: Int?,
        artistToMissing: Boolean,
        coverUri: Uri?,
        resetCover: Boolean,
        onDone: (String) -> Unit,
    ) {
        val newName = name.trim()
        val newArtist = artist.trim()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val coverFile = coverUri?.let {
                        val bytes = readImageAsJpeg(it) ?: throw IOException("Immagine non valida")
                        store.saveCover("manual|$newName|${System.currentTimeMillis()}", bytes)
                    }
                    for (t in target) {
                        val old = store.get(t.id) ?: MetadataStore.Override()
                        store.put(
                            t.id,
                            old.copy(
                                album = newName.ifBlank { old.album },
                                albumArtist = newArtist.ifBlank { old.albumArtist },
                                artist = if (artistToMissing && t.artistMissing && newArtist.isNotBlank()) newArtist else old.artist,
                                year = year ?: old.year,
                                coverPath = when {
                                    coverFile != null -> coverFile.absolutePath
                                    resetCover -> null
                                    else -> old.coverPath
                                },
                            ),
                        )
                    }
                    store.save()
                }
                reloadNow()
                notice = "Album aggiornato"
                onDone(
                    if (newName.isNotBlank()) newName.lowercase()
                    else target.firstOrNull()?.let { if (it.albumMissing) "" else it.album.trim().lowercase() } ?: ""
                )
            } catch (_: Exception) {
                notice = "Impossibile salvare: controlla che l'immagine sia valida"
            }
        }
    }

    /** Modifica a mano i dati di un solo brano. I campi lasciati vuoti non cambiano. */
    fun editTrack(t: Track, title: String, artist: String, album: String, trackNo: Int?) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val old = store.get(t.id) ?: MetadataStore.Override()
                    store.put(
                        t.id,
                        old.copy(
                            title = title.trim().ifBlank { old.title },
                            artist = artist.trim().ifBlank { old.artist },
                            album = album.trim().ifBlank { old.album },
                            trackNo = trackNo ?: old.trackNo,
                        ),
                    )
                    store.save()
                }
                reloadNow()
                notice = "Brano aggiornato"
            } catch (_: Exception) {
                notice = "Impossibile salvare le modifiche"
            }
        }
    }

    /**
     * Unisce più album in uno solo: tutti i brani prendono il nome e l'artista scelti.
     * Se copyCoverFrom è indicato, la sua copertina viene applicata a tutti i brani.
     */
    fun mergeAlbums(groups: List<AlbumGroup>, targetName: String, albumArtist: String, copyCoverFrom: AlbumGroup?) {
        val name = targetName.trim()
        val artist = albumArtist.trim()
        if (name.isEmpty() || groups.size < 2) return
        viewModelScope.launch {
            try {
                val count = withContext(Dispatchers.IO) {
                    val coverFile = copyCoverFrom?.let { g ->
                        val src = g.tracks.firstOrNull { it.coverPath != null } ?: g.tracks.first()
                        coverBytesOf(src)?.let { store.saveCover("merge|$name|${System.currentTimeMillis()}", it) }
                    }
                    val all = groups.flatMap { it.tracks }
                    for (t in all) {
                        val old = store.get(t.id) ?: MetadataStore.Override()
                        store.put(
                            t.id,
                            old.copy(
                                album = name,
                                albumArtist = artist.ifBlank { old.albumArtist },
                                coverPath = coverFile?.absolutePath ?: old.coverPath,
                            ),
                        )
                    }
                    store.save()
                    all.size
                }
                reloadNow()
                notice = "Album uniti: $count brani in “$name”"
            } catch (_: Exception) {
                notice = "Impossibile unire gli album"
            }
        }
    }

    // ---------- ricerca online ----------

    fun startLookup(target: List<Track>, perTrack: Boolean) {
        if (target.isEmpty()) return
        val first = target.first()
        val album = if (!perTrack && !first.albumMissing) first.album else null
        val artistKnown = target.filter { !it.artistMissing }.map { it.artist }.distinct()
        val artist = if (artistKnown.size == 1) artistKnown[0] else null
        val label = album ?: first.title
        val st = LookupState(tracks = target, perTrack = perTrack || album == null, query = label)
        lookup = st
        viewModelScope.launch {
            try {
                val found = if (album != null) {
                    OnlineMetadata.searchReleases(album, artist)
                } else {
                    OnlineMetadata.searchRecordings(first.title, if (first.artistMissing) null else first.artist)
                }
                lookup = st.copy(
                    loading = false,
                    candidates = found,
                    error = if (found.isEmpty()) "Nessun risultato per “$label”." else null,
                )
            } catch (_: Exception) {
                lookup = st.copy(
                    loading = false,
                    error = "Impossibile raggiungere MusicBrainz. Controlla la connessione e riprova.",
                )
            }
        }
    }

    fun closeLookup() { lookup = null }

    fun applyCandidate(c: Candidate, overwrite: Boolean, withCover: Boolean) {
        val st = lookup ?: return
        lookup = st.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val n = doApply(st, c, overwrite, withCover)
                reloadNow()
                notice = if (n == 1) "Aggiornato 1 brano" else "Aggiornati $n brani"
                lookup = null
            } catch (_: Exception) {
                lookup = st.copy(
                    busy = false,
                    error = "Operazione non riuscita. Controlla la connessione e riprova.",
                )
            }
        }
    }

    private suspend fun doApply(st: LookupState, c: Candidate, overwrite: Boolean, withCover: Boolean): Int {
        val detail = OnlineMetadata.fetchRelease(c.releaseId)
        val coverBytes = if (withCover) OnlineMetadata.fetchCover(c.releaseId) else null
        return withContext(Dispatchers.IO) {
            val coverFile = coverBytes?.let { store.saveCover(detail.title.lowercase(), it) }
            var changed = 0
            for (t in st.tracks) {
                val remote = matchRemote(t, detail, st.tracks.size)
                val old = store.get(t.id) ?: MetadataStore.Override()
                var title = old.title
                var artist = old.artist
                var album = old.album
                var year = old.year
                var cover = old.coverPath
                var albumArtist = old.albumArtist

                if (overwrite || t.albumArtist == null) {
                    val aa = if (st.perTrack) c.artist else detail.artist
                    if (aa.isNotBlank()) albumArtist = aa
                }
                if (overwrite || t.albumMissing) {
                    if (detail.title.isNotBlank()) album = detail.title
                }
                if (overwrite || t.artistMissing) {
                    val a = if (st.perTrack) c.artist else (remote?.artist?.ifBlank { null } ?: detail.artist)
                    if (a.isNotBlank()) artist = a
                }
                if (overwrite || t.titleMissing) {
                    val newTitle = if (st.perTrack) c.recordingTitle else remote?.title
                    if (!newTitle.isNullOrBlank()) title = newTitle
                }
                if (detail.year > 0 && (overwrite || t.year == 0)) year = detail.year
                if (coverFile != null) cover = coverFile.absolutePath

                store.put(
                    t.id,
                    old.copy(title = title, artist = artist, album = album, year = year, coverPath = cover, albumArtist = albumArtist),
                )
                changed++
            }
            store.save()
            changed
        }
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun matchRemote(t: Track, d: ReleaseDetail, localCount: Int): RemoteTrack? {
        if (!t.titleMissing) {
            val n = norm(t.title)
            d.tracks.firstOrNull { norm(it.title) == n }?.let { return it }
        }
        if (t.trackNo > 0 && localCount >= 2) {
            d.tracks.firstOrNull { it.number == t.trackNo }?.let { return it }
        }
        return null
    }
}
