package com.sonora.player

import android.app.Application
import android.content.ComponentName
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.provider.MediaStore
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import android.content.Context
import android.os.Build
import androidx.compose.runtime.mutableStateMapOf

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

    /** Richiesta di Android da mostrare all'utente (permesso di scrittura o di eliminazione). */
    var intentToLaunch by mutableStateOf<IntentSender?>(null); private set

    /** Testo di avanzamento mentre si scrive nei file, oppure null. */
    var writeProgress by mutableStateOf<String?>(null); private set

    /** Brani con modifiche non ancora scritte nei file. */
    var pendingEdits by mutableIntStateOf(0); private set

    private sealed interface Pending {
        class Write(val ids: List<Long>) : Pending
        class Trash(val tracks: List<Track>) : Pending
    }

    private var pending: Pending? = null
    private val writeQueue = ArrayDeque<List<Long>>()
    private var flushOk = 0
    private var flushFail = 0
    private val failures = ArrayList<String>()

    /** Dettaglio dei brani non scritti nell'ultima operazione, mostrato in una finestra. */
    var writeReport by mutableStateOf<List<String>?>(null)

    /** Brano per cui è aperta la finestra "Usa come suoneria o sveglia". */
    var useAsTrack by mutableStateOf<Track?>(null); private set

    enum class UseAs { RINGTONE, ALARM_DEFAULT, ALARM_NEW }
    private val writtenPaths = ArrayList<String>()

    private val prefs by lazy { getApplication<Application>().getSharedPreferences("sonora", Context.MODE_PRIVATE) }

    /** Dischi per cui l'utente ha scelto se ripeterli (true) oppure no (false). */
    val albumLoops = mutableStateMapOf<String, Boolean>()

    // ---------- playlist ----------

    var playlists by mutableStateOf<List<Playlist>>(emptyList()); private set

    /** Brani in attesa di essere aggiunti a una playlist (apre la finestra di scelta). */
    var addToPlaylistTracks by mutableStateOf<List<Track>?>(null)

    private fun savePlaylists(list: List<Playlist>) {
        playlists = list
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) { PlaylistStore.save(ctx, list) }
    }

    private fun item(t: Track) = PlaylistItem(t.id, t.title, t.artist, t.durationMs)

    fun createPlaylist(name: String, tracksToAdd: List<Track> = emptyList()): String {
        val id = java.util.UUID.randomUUID().toString()
        val n = name.trim().ifEmpty { "Nuova playlist" }
        savePlaylists(playlists + Playlist(id, n, tracksToAdd.distinctBy { it.id }.map { item(it) }))
        return id
    }

    fun renamePlaylist(id: String, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        savePlaylists(playlists.map { if (it.id == id) it.copy(name = n) else it })
    }

    fun deletePlaylist(id: String) = savePlaylists(playlists.filter { it.id != id })

    fun addToPlaylist(id: String, list: List<Track>) {
        var added = 0
        savePlaylists(
            playlists.map { p ->
                if (p.id != id) p else {
                    val have = p.items.map { it.id }.toMutableSet()
                    val extra = list.filter { have.add(it.id) }.map { item(it) }
                    added = extra.size
                    p.copy(items = p.items + extra)
                }
            },
        )
        val name = playlists.firstOrNull { it.id == id }?.name ?: ""
        notice = if (added == 0) "Già presenti in «$name»" else if (added == 1) "Aggiunto a «$name»" else "Aggiunti $added brani a «$name»"
    }

    fun removeFromPlaylist(id: String, position: Int) {
        savePlaylists(
            playlists.map { p ->
                if (p.id != id || position !in p.items.indices) p else p.copy(items = p.items.filterIndexed { i, _ -> i != position })
            },
        )
    }

    fun moveInPlaylist(id: String, from: Int, to: Int) {
        savePlaylists(
            playlists.map { p ->
                if (p.id != id || from !in p.items.indices || to !in p.items.indices) p else {
                    val l = p.items.toMutableList()
                    l.add(to, l.removeAt(from))
                    p.copy(items = l)
                }
            },
        )
    }

    /** Per ogni voce della playlist, il brano della libreria (o null se non si trova più). */
    fun resolvePlaylist(p: Playlist): List<Track?> = PlaylistStore.resolve(p, tracks, tracks.associateBy { it.id })

    fun playPlaylist(p: Playlist, startIndex: Int, shuffleOn: Boolean) {
        val found = resolvePlaylist(p)
        val list = found.filterNotNull()
        if (list.isEmpty()) {
            notice = "Nessun brano trovato in questa playlist"
            return
        }
        val c = controller
        val start = if (startIndex in found.indices) found[startIndex]?.let { t -> list.indexOfFirst { it.id == t.id } } ?: 0 else 0
        c?.shuffleModeEnabled = shuffleOn
        playFrom(list, if (shuffleOn && startIndex < 0) 0 else start.coerceAtLeast(0))
    }

    fun exportPlaylist(p: Playlist, out: Uri) {
        val ctx = getApplication<Application>()
        val found = resolvePlaylist(p).filterNotNull()
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val text = PlaylistStore.toM3u(ctx, p, found)
                    ctx.contentResolver.openOutputStream(out)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
                } catch (_: Exception) {
                    false
                }
            }
            notice = if (ok) "Playlist esportata (${found.size} brani)" else "Esportazione non riuscita"
        }
    }

    fun importPlaylist(uri: Uri, fileName: String) {
        val ctx = getApplication<Application>()
        val snapshot = tracks
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                try {
                    val text = ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
                    PlaylistStore.parseM3u(ctx, text, snapshot)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            if (found.isEmpty()) {
                notice = "Nessun brano riconosciuto nel file"
            } else {
                createPlaylist(fileName.substringBeforeLast('.').ifEmpty { "Playlist importata" }, found)
                notice = "Playlist importata: ${found.size} brani"
            }
        }
    }

    // ---------- copia di sicurezza ----------

    fun exportBackup(out: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    ctx.contentResolver.openOutputStream(out)?.use { Backup.export(ctx, it) } != null
                } catch (_: Exception) {
                    false
                }
            }
            notice = if (ok) "Copia salvata" else "Salvataggio della copia non riuscito"
        }
    }

    fun importBackup(input: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val msg = withContext(Dispatchers.IO) {
                try {
                    ctx.contentResolver.openInputStream(input)?.use { Backup.import(ctx, it) } ?: "Non riesco a leggere il file"
                } catch (e: Exception) {
                    "Importazione non riuscita: ${e.message ?: "file non valido"}"
                }
            }
            store.reload()
            playlists = PlaylistStore.load(ctx)
            reloadNow()
            notice = "$msg. Chiudi e riapri l'app per applicare anche le impostazioni"
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    init {
        val ctx = getApplication<Application>()
        playlists = PlaylistStore.load(ctx)
        prefs.all.forEach { (k, v) ->
            if (k.startsWith("loop:") && v is Boolean) albumLoops[k.removePrefix("loop:")] = v
        }
        val token = SessionToken(ctx, ComponentName(ctx, MusicService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            try {
                val c = future.get()
                controller = c
                // Servizio appena avviato: riprende la ripetizione scelta l'ultima volta.
                val saved = prefs.getInt("repeat", -1)
                if (saved >= 0 && c.mediaItemCount == 0) c.repeatMode = saved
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

    var manualEdits by mutableIntStateOf(0); private set

    /** Rilegge la libreria, per esempio dopo aver cambiato le cartelle da escludere. */
    fun reloadLibrary() {
        viewModelScope.launch { reloadNow() }
    }

    /** Scelta esplicita dell'utente: le sue modifiche a mano non valgono più e si torna ai dati dei file. */
    fun forgetManualEdits() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                store.clearAllManual()
                store.save()
                store.pruneCovers()
            }
            reloadNow()
            notice = "Le modifiche a mano sono state dimenticate"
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
        pendingEdits = list.count { store.get(it.id) != null }
        manualEdits = store.manualCount()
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

    /** Avvia un album applicando la scelta "Ripeti disco", se l'utente ne ha fatta una. */
    fun playAlbum(album: AlbumGroup, startIndex: Int) {
        val c = controller ?: return
        albumLoops[album.key]?.let { loop ->
            c.repeatMode = if (loop) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
            prefs.edit().putInt("repeat", c.repeatMode).apply()
        }
        playFrom(album.tracks, startIndex)
    }

    fun setAlbumLoop(key: String, on: Boolean) {
        albumLoops[key] = on
        prefs.edit().putBoolean("loop:$key", on).apply()
        // Se questo disco è in riproduzione, la scelta vale subito.
        val c = controller ?: return
        val album = albums.firstOrNull { it.key == key } ?: return
        if (album.tracks.any { it.id == currentTrack?.id }) {
            c.repeatMode = if (on) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
            prefs.edit().putInt("repeat", c.repeatMode).apply()
        }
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
        prefs.edit().putInt("repeat", c.repeatMode).apply()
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
        artistToAll: Boolean,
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
                    val inferredArtist = Library.albumArtistOf(target)
                    for (t in target) {
                        val old = store.get(t.id) ?: MetadataStore.Override()
                        val newTrackArtist = when {
                            newArtist.isBlank() -> null
                            artistToAll -> newArtist
                            artistToMissing && t.artistMissing -> newArtist
                            else -> null
                        }
                        store.lockManual(
                            t.id,
                            MetadataStore.Override(
                                album = newName.takeIf { it.isNotBlank() && it != t.album },
                                albumArtist = newArtist.takeIf { it.isNotBlank() && it != inferredArtist },
                                artist = newTrackArtist,
                                year = year?.takeIf { it != t.year },
                                coverPath = coverFile?.absolutePath,
                            ),
                        )
                        if (resetCover && coverFile == null) store.clearManualCover(t.id)
                        store.put(
                            t.id,
                            old.copy(
                                album = newName.ifBlank { old.album },
                                albumArtist = newArtist.ifBlank { old.albumArtist },
                                artist = when {
                                    newArtist.isBlank() -> old.artist
                                    artistToAll -> newArtist
                                    artistToMissing && t.artistMissing -> newArtist
                                    else -> old.artist
                                },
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
                flushToFiles(target.map { it.id })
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
                    // Ciò che hai cambiato a mano resta tuo: nessuna ricerca lo sostituirà.
                    store.lockManual(
                        t.id,
                        MetadataStore.Override(
                            title = title.trim().takeIf { it.isNotBlank() && it != t.title },
                            artist = artist.trim().takeIf { it.isNotBlank() && it != t.artist },
                            album = album.trim().takeIf { it.isNotBlank() && it != t.album },
                            trackNo = trackNo?.takeIf { it != t.trackNo },
                        ),
                    )
                    store.save()
                }
                reloadNow()
                notice = "Brano aggiornato"
                flushToFiles(listOf(t.id))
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
                        store.lockManual(
                            t.id,
                            MetadataStore.Override(
                                album = name,
                                albumArtist = artist.takeIf { it.isNotBlank() },
                                coverPath = coverFile?.absolutePath,
                            ),
                        )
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
                flushToFiles(groups.flatMap { it.tracks }.map { it.id })
            } catch (_: Exception) {
                notice = "Impossibile unire gli album"
            }
        }
    }

    // ---------- scrittura nei file ----------

    /** Scrive nei file audio tutte le correzioni ancora in sospeso. */
    fun flushAll() {
        flushToFiles(tracks.filter { store.get(it.id) != null }.map { it.id })
    }

    /**
     * Scrive nei file le correzioni dei brani indicati. Android chiede prima il permesso
     * all'utente; a scrittura riuscita la correzione viene tolta dall'app, perché ora è nel file.
     */
    fun flushToFiles(ids: Collection<Long>) {
        val candidates = ids.filter { id -> index[id.toString()] != null && store.get(id) != null }
        if (candidates.isEmpty() || pending != null) return
        val (valid, skipped) = candidates.partition { TagWriter.isSupported(index[it.toString()]!!.ext) }
        writeQueue.clear()
        valid.chunked(80).forEach { writeQueue.addLast(it) }
        flushOk = 0
        flushFail = skipped.size
        failures.clear()
        skipped.forEach { failures.add("${label(it)}: formato non supportato") }
        writtenPaths.clear()
        nextWriteChunk()
    }

    private fun nextWriteChunk() {
        val chunk = writeQueue.removeFirstOrNull()
        if (chunk == null) {
            finishFlush()
            return
        }
        val uris = chunk.mapNotNull { index[it.toString()]?.uri }
        pending = Pending.Write(chunk)
        if (Build.VERSION.SDK_INT < 30) {
            // Android 10: nessuna richiesta per file; basta il permesso di scrittura già concesso.
            onIntentResult(true)
            return
        }
        try {
            intentToLaunch = MediaStore.createWriteRequest(getApplication<Application>().contentResolver, uris).intentSender
        } catch (_: Exception) {
            pending = null
            flushFail += chunk.size
            chunk.forEach { failures.add("${label(it)}: permesso di scrittura non disponibile") }
            nextWriteChunk()
        }
    }

    fun openUseAs(t: Track) { useAsTrack = t }

    fun closeUseAs() { useAsTrack = null }

    /** Copia il brano nelle cartelle di sistema e lo imposta, oppure apre l'app Orologio. */
    fun applyUseAs(t: Track, what: UseAs, hour: Int = 7, minute: Int = 0) {
        useAsTrack = null
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                when (what) {
                    UseAs.RINGTONE -> {
                        val uri = withContext(Dispatchers.IO) { RingtoneHelper.install(ctx, t, RingtoneHelper.Kind.RINGTONE) }
                        RingtoneHelper.setDefault(ctx, RingtoneHelper.Kind.RINGTONE, uri)
                        notice = "“${t.title}” è ora la suoneria del telefono"
                    }
                    UseAs.ALARM_DEFAULT -> {
                        val uri = withContext(Dispatchers.IO) { RingtoneHelper.install(ctx, t, RingtoneHelper.Kind.ALARM) }
                        RingtoneHelper.setDefault(ctx, RingtoneHelper.Kind.ALARM, uri)
                        notice = "“${t.title}” è ora il suono predefinito delle sveglie"
                    }
                    UseAs.ALARM_NEW -> {
                        val uri = withContext(Dispatchers.IO) { RingtoneHelper.install(ctx, t, RingtoneHelper.Kind.ALARM) }
                        ctx.startActivity(RingtoneHelper.alarmIntent(uri, hour, minute, t.title))
                        notice = "Sveglia inviata all'app Orologio: controlla l'ora e conferma"
                    }
                }
            } catch (_: android.content.ActivityNotFoundException) {
                notice = "Nessuna app Orologio disponibile per creare la sveglia"
            } catch (_: SecurityException) {
                notice = "Permesso mancante: concedi a Sonora “Modifica le impostazioni di sistema”"
            } catch (e: Exception) {
                notice = "Operazione non riuscita (${e.javaClass.simpleName})"
            }
        }
    }

    fun dismissReport() {
        writeReport = null
    }

    fun intentConsumed() {
        intentToLaunch = null
    }

    /** Chiamata quando l'utente risponde alla richiesta di Android. */
    fun onIntentResult(ok: Boolean) {
        val p = pending
        pending = null
        intentToLaunch = null
        when (p) {
            is Pending.Write -> {
                if (!ok) {
                    flushFail += p.ids.size + writeQueue.sumOf { it.size }
                    (p.ids + writeQueue.flatten()).forEach { failures.add("${label(it)}: permesso negato") }
                    writeQueue.clear()
                    finishFlush()
                } else {
                    viewModelScope.launch {
                        writeChunk(p.ids)
                        nextWriteChunk()
                    }
                }
            }
            is Pending.Trash -> {
                if (ok) viewModelScope.launch { afterTrash(p.tracks) } else notice = "Eliminazione annullata"
            }
            null -> {}
        }
    }

    private suspend fun writeChunk(ids: List<Long>) {
        val ctx = getApplication<Application>()
        withContext(Dispatchers.IO) {
            ids.forEachIndexed { i, id ->
                val t = index[id.toString()]
                val ov = store.get(id)
                if (t != null && ov != null) {
                    writeProgress = "Scrivo nei file: ${flushOk + flushFail + 1} di ${flushOk + flushFail + (ids.size - i) + writeQueue.sumOf { it.size }}"
                    try {
                        TagWriter.write(ctx, t, ov)?.let { writtenPaths.add(it) }
                        store.remove(id)
                        flushOk++
                    } catch (e: Exception) {
                        flushFail++
                        failures.add("${label(id)}: ${reason(e)}")
                    }
                }
            }
            store.save()
            store.pruneCovers()
        }
    }

    private fun label(id: Long): String {
        val t = index[id.toString()] ?: return "brano $id"
        return "${t.title} (${t.ext.ifBlank { "?" }})"
    }

    private fun reason(e: Exception): String = when (e) {
        is TagWriter.UnsupportedFormat -> e.message ?: "formato non supportato"
        is SecurityException -> "permesso negato da Android"
        is java.io.FileNotFoundException -> "file non trovato o non scrivibile"
        is org.jaudiotagger.audio.exceptions.CannotReadException -> "file non leggibile dalla libreria"
        else -> e.javaClass.simpleName + (e.message?.let { ": " + it.take(80) } ?: "")
    }

    private fun finishFlush() {
        viewModelScope.launch {
            writeProgress = "Aggiorno la libreria…"
            val paths = writtenPaths.toList()
            writtenPaths.clear()
            withTimeoutOrNull(10_000) { rescan(paths) }
            reloadNow()
            CoverCache.clear()
            writeProgress = null
            if (failures.isNotEmpty()) writeReport = failures.toList()
            notice = when {
                flushFail == 0 && flushOk > 0 -> "Scritto nei file: $flushOk " + if (flushOk == 1) "brano" else "brani"
                flushOk == 0 -> "Nessun file modificato. Le correzioni restano nell'app."
                else -> "Scritti nei file $flushOk brani, $flushFail non riusciti (restano nell'app)"
            }
        }
    }

    private suspend fun rescan(paths: List<String>) {
        if (paths.isEmpty()) return
        val ctx = getApplication<Application>()
        suspendCancellableCoroutine<Unit> { cont ->
            val lock = Any()
            var left = paths.size
            MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null) { _, _ ->
                synchronized(lock) {
                    left--
                    if (left == 0 && cont.isActive) cont.resume(Unit)
                }
            }
        }
    }

    // ---------- eliminazione ----------

    /** Sposta nel cestino di Android i file dei brani indicati, dopo la conferma di Android. */
    fun deleteTracks(list: List<Track>) {
        if (list.isEmpty() || pending != null) return
        if (Build.VERSION.SDK_INT < 30) {
            // Android 10 non ha il cestino: i file vengono eliminati davvero.
            viewModelScope.launch {
                val resolver = getApplication<Application>().contentResolver
                val deleted = withContext(Dispatchers.IO) {
                    list.filter { t -> try { resolver.delete(t.uri, null, null) > 0 } catch (_: Exception) { false } }
                }
                if (deleted.isEmpty()) notice = "Impossibile eliminare i file" else afterTrash(deleted, permanent = true)
            }
            return
        }
        pending = Pending.Trash(list)
        try {
            intentToLaunch = MediaStore.createTrashRequest(
                getApplication<Application>().contentResolver,
                list.map { it.uri },
                true,
            ).intentSender
        } catch (_: Exception) {
            pending = null
            notice = "Impossibile eliminare i file"
        }
    }

    private suspend fun afterTrash(list: List<Track>, permanent: Boolean = false) {
        val ids = list.map { it.id }.toSet()
        controller?.let { c ->
            for (i in c.mediaItemCount - 1 downTo 0) {
                val mid = c.getMediaItemAt(i).mediaId.toLongOrNull()
                if (mid != null && mid in ids) c.removeMediaItem(i)
            }
        }
        withContext(Dispatchers.IO) {
            ids.forEach { store.remove(it); store.removeManual(it) }
            store.save()
            store.pruneCovers()
        }
        reloadNow()
        notice = when {
            permanent -> if (ids.size == 1) "Brano eliminato" else "${ids.size} brani eliminati"
            ids.size == 1 -> "Brano spostato nel cestino"
            else -> "${ids.size} brani spostati nel cestino"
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
                    error = "Impossibile raggiungere le fonti online. Controlla la connessione e riprova.",
                )
            }
        }
    }

    fun closeLookup() { lookup = null }

    /** Legge i dettagli del risultato scelto, per mostrare cosa verrà applicato. */
    fun selectCandidate(c: Candidate) {
        val st = lookup ?: return
        if (st.detailFor == c) return
        lookup = st.copy(detailFor = c, detail = null, detailLoading = true, error = null)
        viewModelScope.launch {
            val detail = try {
                OnlineMetadata.fetchRelease(c)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val cur = lookup
            if (cur != null && cur.detailFor == c) {
                lookup = cur.copy(
                    detail = detail,
                    detailLoading = false,
                    error = if (detail == null) "Impossibile leggere i dettagli di questo risultato." else null,
                )
            }
        }
    }

    /** Quanti dei brani scelti vengono riconosciuti nel risultato selezionato. */
    fun matchedCount(st: LookupState): Int {
        val d = st.detail ?: return 0
        return st.tracks.count { matchRemote(it, d, st.tracks.size) != null }
    }

    fun applyCandidate(c: Candidate, overwrite: Boolean, withCover: Boolean) {
        val st = lookup ?: return
        lookup = st.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val r = doApply(st, c, overwrite, withCover)
                reloadNow()
                if (r.ids.isEmpty()) {
                    // Resta aperta la finestra, così si può cambiare risultato o opzioni.
                    lookup = lookup?.copy(
                        busy = false,
                        error = if (overwrite) {
                            "Nessuna modifica: i dati di questo risultato coincidono già con quelli dei brani."
                        } else {
                            "Nessuna modifica: ai brani non manca nessun dato. Attiva “Sostituisci i tag già presenti” per sovrascriverli."
                        },
                    )
                    return@launch
                }
                notice = "Aggiornati ${r.ids.size} brani su ${st.tracks.size}: " + r.fields.joinToString(", ") +
                    if (r.coverMissing) ". Copertina non trovata" else ""
                lookup = null
                flushToFiles(r.ids)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                lookup = lookup?.copy(
                    busy = false,
                    error = "Operazione non riuscita. Controlla la connessione e riprova.",
                )
            }
        }
    }

    private class Applied(val ids: List<Long>, val fields: Set<String>, val coverMissing: Boolean)

    private suspend fun doApply(st: LookupState, c: Candidate, overwrite: Boolean, withCover: Boolean): Applied {
        val detail = st.detail?.takeIf { st.detailFor == c } ?: OnlineMetadata.fetchRelease(c)
        val coverBytes = if (withCover) OnlineMetadata.fetchCover(c) else null
        return withContext(Dispatchers.IO) {
            val coverFile = coverBytes?.let { store.saveCover(detail.title.lowercase(), it) }
            val ids = ArrayList<Long>()
            val fields = linkedSetOf<String>()
            for (t in st.tracks) {
                val remote = matchRemote(t, detail, st.tracks.size)
                val old = store.get(t.id) ?: MetadataStore.Override()
                val mine = store.getManual(t.id)
                var n = old
                var any = false
                fun mark(name: String) { any = true; fields.add(name) }

                if (mine?.albumArtist == null && (overwrite || t.albumArtist == null)) {
                    val aa = if (st.perTrack) c.artist else detail.artist
                    if (aa.isNotBlank() && aa != t.albumArtist) { n = n.copy(albumArtist = aa); mark("artista dell'album") }
                }
                if (mine?.album == null && (overwrite || t.albumMissing)) {
                    if (detail.title.isNotBlank() && detail.title != t.album) { n = n.copy(album = detail.title); mark("album") }
                }
                if (mine?.artist == null && (overwrite || t.artistMissing)) {
                    // Senza un brano riconosciuto non si tocca l'artista già scritto, per non perdere gli ospiti.
                    val a = if (st.perTrack) c.artist
                    else remote?.artist?.ifBlank { null } ?: if (t.artistMissing) detail.artist else null
                    if (!a.isNullOrBlank() && a != t.artist) { n = n.copy(artist = a); mark("artista") }
                }
                if (mine?.title == null && (overwrite || t.titleMissing)) {
                    val newTitle = if (st.perTrack) c.recordingTitle else remote?.title
                    if (!newTitle.isNullOrBlank() && newTitle != t.title) { n = n.copy(title = newTitle); mark("titolo") }
                }
                if (mine?.year == null && detail.year > 0 && (overwrite || t.year == 0) && detail.year != t.year) {
                    n = n.copy(year = detail.year); mark("anno")
                }
                if (coverFile != null && mine?.coverPath == null) { n = n.copy(coverPath = coverFile.absolutePath); mark("copertina") }

                if (any) {
                    store.put(t.id, n)
                    ids.add(t.id)
                }
            }
            store.save()
            Applied(ids, fields, withCover && coverBytes == null)
        }
    }

    /** Titolo confrontabile: senza accenti, parentesi, "feat." e punteggiatura. */
    private fun norm(s: String): String {
        val plain = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        val stripped = plain
            .replace(Regex("[(\\[].*?[)\\]]"), " ")
            .replace(Regex("\\b(feat|ft|featuring)\\b.*$"), " ")
            .filter { it.isLetterOrDigit() }
        return stripped.ifEmpty { plain.filter { it.isLetterOrDigit() } }
    }

    private fun matchRemote(t: Track, d: ReleaseDetail, localCount: Int): RemoteTrack? {
        if (!t.titleMissing) {
            val n = norm(t.title)
            d.tracks.firstOrNull { norm(it.title) == n }?.let { return it }
            if (n.length >= 4) {
                d.tracks.firstOrNull { val r = norm(it.title); r.length >= 4 && (r.contains(n) || n.contains(r)) }
                    ?.let { return it }
            }
        }
        if (t.trackNo > 0 && localCount >= 2) {
            d.tracks.firstOrNull { it.number == t.trackNo }?.let { return it }
        }
        return null
    }
}
