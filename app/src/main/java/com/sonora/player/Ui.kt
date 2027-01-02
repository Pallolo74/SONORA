package com.sonora.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share

// ---------------------------------------------------------------- utilità

fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

object CoverCache {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun key(t: Track, px: Int) = "${t.id}_${px}_${t.coverPath}"

    fun peek(t: Track, px: Int): Bitmap? = cache.get(key(t, px))

    fun clear() {
        cache.evictAll()
    }

    fun load(ctx: Context, t: Track, px: Int): Bitmap? {
        peek(t, px)?.let { return it }
        val bmp: Bitmap? = try {
            if (t.coverPath != null) {
                BitmapFactory.decodeFile(t.coverPath)
            } else {
                ctx.contentResolver.loadThumbnail(t.uri, Size(px, px), null)
            }
        } catch (_: Exception) {
            null
        }
        if (bmp != null) cache.put(key(t, px), bmp)
        return bmp
    }
}

@Composable
fun Cover(track: Track?, modifier: Modifier = Modifier, px: Int = 160, radius: Dp = 8.dp) {
    val ctx = LocalContext.current
    var bmp by remember(track?.id, track?.coverPath, px) {
        mutableStateOf(track?.let { CoverCache.peek(it, px) })
    }
    LaunchedEffect(track?.id, track?.coverPath, px) {
        if (track != null && bmp == null) {
            bmp = withContext(Dispatchers.IO) { CoverCache.load(ctx, track, px) }
        }
    }
    val seed = ((track?.title ?: "") + (track?.artist ?: "")).hashCode()
    val placeholder = Color.hsv((abs(seed) % 360).toFloat(), 0.40f, 0.45f)
    Box(
        modifier.clip(RoundedCornerShape(radius)).background(placeholder),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                (track?.title?.firstOrNull()?.uppercase() ?: "♪"),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )
        }
    }
}

/** Apre le impostazioni; l'intestazione mostra l'ingranaggio solo se è impostata. */
internal val LocalOpenSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Dati della ricerca di una schermata: l'intestazione mostra la lente e, toccandola, una riga di ricerca. */
internal class SearchSpec(val query: String, val onChange: (String) -> Unit, val hint: String)

@Composable
internal fun Header(
    title: String,
    subtitle: String? = null,
    search: SearchSpec? = null,
    action: @Composable () -> Unit = {},
) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    val shown = search != null && (open || search.query.isNotEmpty())
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            action()
            if (search != null) {
                IconButton(onClick = {
                    if (shown) {
                        search.onChange("")
                        open = false
                    } else {
                        open = true
                    }
                }) {
                    Icon(
                        if (shown) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = if (shown) "Chiudi la ricerca" else "Cerca",
                    )
                }
            }
            LocalOpenSettings.current?.let { openSettings ->
                IconButton(onClick = openSettings) {
                    Icon(Icons.Filled.Settings, contentDescription = "Impostazioni")
                }
            }
        }
        if (shown && search != null) CompactSearch(search.query, search.onChange, search.hint)
    }
}

@Composable
fun PermissionScreen(onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Sonora", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(
            "Per mostrare la tua musica serve il permesso di leggere i file audio del telefono. " +
                "Niente pubblicità e nessun dato lascia il dispositivo, tranne le ricerche di tag e copertine che avvii tu.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAsk) { Text("Consenti accesso alla musica") }
    }
}

// ---------------------------------------------------------------- brani

@Composable
fun SongsScreen(vm: PlayerViewModel, listState: LazyListState, query: String, onQueryChange: (String) -> Unit) {
    var editingTrack by remember { mutableStateOf<Track?>(null) }
    val filtered = remember(vm.tracks, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) vm.tracks
        else vm.tracks.filter { "${it.title} ${it.artist} ${it.album}".lowercase().contains(q) }
    }
    val letters = remember(filtered) { filtered.map { Library.indexLetter(it.title) } }
    var selecting by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Header(
            "Sonora",
            if (vm.tracks.isEmpty()) null else "${filtered.size} brani",
            search = SearchSpec(query, onQueryChange, "Cerca titolo, artista o album"),
        ) {
            if (vm.tracks.isNotEmpty() && !selecting) {
                IconButton(onClick = { selecting = true; picked = emptySet() }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Scegli brani da eliminare")
                }
            }
            if (vm.pendingEdits > 0) {
                IconButton(onClick = { vm.flushAll() }) {
                    Icon(
                        Icons.Filled.Save,
                        contentDescription = "Scrivi nei file le modifiche in sospeso (${vm.pendingEdits} brani)",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(onClick = { vm.loadLibrary() }) { Icon(Icons.Filled.Refresh, contentDescription = "Aggiorna la libreria") }
        }
        if (selecting) {
            SelectionBar(
                count = picked.size,
                total = filtered.size,
                onAll = { picked = if (picked.size == filtered.size) emptySet() else filtered.map { it.id }.toSet() },
                onCancel = { selecting = false; picked = emptySet() },
                onDelete = { confirmDelete = true },
                onShare = { ShareHelper.share(ctx, filtered.filter { it.id in picked }) },
                onAddToPlaylist = { vm.addToPlaylistTracks = filtered.filter { it.id in picked } },
            )
        }
        if (vm.pendingEdits > 0) {
            Text(
                "${vm.pendingEdits} brani hanno modifiche non ancora scritte nei file. Tocca il pulsante di salvataggio in alto.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        when {
            vm.loading && vm.tracks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            vm.tracks.isEmpty() -> EmptyNote("Non ho trovato musica sul telefono. Copia dei brani nella memoria e tocca Aggiorna.")
            filtered.isEmpty() -> EmptyNote("Nessun risultato per “$query”.")
            else -> FastScrollLazyColumn(listState, letters, Modifier.fillMaxSize()) {
                itemsIndexed(filtered, key = { _, t -> t.id }) { i, t ->
                    TrackRow(
                        t = t,
                        selected = vm.currentTrack?.id == t.id,
                        onClick = {
                            if (selecting) picked = if (t.id in picked) picked - t.id else picked + t.id
                            else vm.playFrom(filtered, i)
                        },
                        selectMode = selecting,
                        checked = t.id in picked,
                    ) {
                        if (!selecting) {
                            IconButton(onClick = { ShareHelper.share(ctx, listOf(t), t.title) }) {
                                Icon(Icons.Filled.Share, contentDescription = "Condividi ${t.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { editingTrack = t }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Modifica ${t.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        val chosen = filtered.filter { it.id in picked }
        ConfirmDeleteDialog(
            title = if (chosen.size == 1) "Eliminare il brano?" else "Eliminare ${chosen.size} brani?",
            text = if (android.os.Build.VERSION.SDK_INT >= 30) {
                "I brani scelti vengono spostati nel cestino di Android, da cui puoi recuperarli per un certo periodo."
            } else {
                "I brani scelti vengono eliminati dal telefono e non si possono recuperare."
            },
            onConfirm = {
                confirmDelete = false
                selecting = false
                picked = emptySet()
                vm.deleteTracks(chosen)
            },
            onDismiss = { confirmDelete = false },
        )
    }
    editingTrack?.let { t ->
        EditTrackDialog(
            track = t,
            onSave = { title, artist, albumName, number ->
                editingTrack = null
                vm.editTrack(t, title, artist, albumName, number)
            },
            onDelete = {
                editingTrack = null
                vm.deleteTracks(listOf(t))
            },
            onUseAs = {
                editingTrack = null
                vm.openUseAs(t)
            },
            onShare = {
                editingTrack = null
                ShareHelper.share(ctx, listOf(t), t.title)
            },
            onAddToPlaylist = {
                editingTrack = null
                vm.addToPlaylistTracks = listOf(t)
            },
            onDismiss = { editingTrack = null },
        )
    }
}

@Composable
internal fun EmptyNote(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun TrackRow(
    t: Track,
    selected: Boolean,
    onClick: () -> Unit,
    showNumber: Boolean = false,
    selectMode: Boolean = false,
    checked: Boolean = false,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selectMode) {
            Checkbox(checked = checked, onCheckedChange = { onClick() })
        }
        if (showNumber) {
            Text(
                if (t.trackNo > 0) t.trackNo.toString() else "–",
                modifier = Modifier.width(24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Cover(t, Modifier.size(48.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                t.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "${t.artist} · ${fmt(t.durationMs)}" + if (t.needsInfo) " · manca: ${t.missingLabel}" else "",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing()
    }
}

// ---------------------------------------------------------------- album

@Composable
fun AlbumRow(
    a: AlbumGroup,
    onClick: () -> Unit,
    selecting: Boolean = false,
    checked: Boolean = false,
    onEdit: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = if (onEdit != null) 4.dp else 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selecting) Checkbox(checked = checked, onCheckedChange = { onClick() })
        Cover(a.tracks.firstOrNull { it.coverPath != null } ?: a.tracks.first(), Modifier.size(56.dp), px = 200)
        Column(Modifier.weight(1f)) {
            Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text(
                "${a.artist} · ${a.tracks.size} brani",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!selecting && a.missingCount > 0) {
            Text(
                "${a.missingCount} da completare",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (!selecting && onEdit != null) {
            IconButton(onClick = onEdit) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = "Modifica l'album ${a.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun AlbumsScreen(
    vm: PlayerViewModel,
    listState: LazyListState,
    query: String,
    onQueryChange: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    var editingKey by remember { mutableStateOf<String?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var showMerge by remember { mutableStateOf(false) }
    val filtered = remember(vm.albums, query) { vm.albums.filter { albumMatches(it, query) } }
    val letters = remember(filtered) { filtered.map { Library.indexLetter(it.name) } }

    Column(Modifier.fillMaxSize()) {
        Header(
            "Album",
            if (vm.albums.isEmpty()) null else "${filtered.size} album",
            search = SearchSpec(query, onQueryChange, "Cerca album, artista o brano"),
        ) {
            if (selecting) {
                TextButton(onClick = { selecting = false; selected = emptySet() }) { Text("Annulla") }
                TextButton(enabled = selected.size >= 2, onClick = { showMerge = true }) { Text("Unisci (${selected.size})") }
            } else if (vm.albums.size >= 2) {
                TextButton(onClick = { selecting = true }) { Text("Unisci") }
            }
        }
        if (selecting) {
            Text(
                "Seleziona due o più album da unire. Puoi cercare e selezionare anche album diversi.",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            vm.albums.isEmpty() -> EmptyNote("Gli album compaiono qui quando la libreria è caricata.")
            filtered.isEmpty() -> EmptyNote("Nessun risultato per “$query”.")
            else -> FastScrollLazyColumn(listState, letters, Modifier.fillMaxSize()) {
                itemsIndexed(filtered, key = { _, a -> a.key }) { _, a ->
                    AlbumRow(
                        a,
                        selecting = selecting,
                        checked = a.key in selected,
                        onEdit = { editingKey = a.key },
                        onClick = {
                            if (selecting) selected = if (a.key in selected) selected - a.key else selected + a.key
                            else onOpen(a.key)
                        },
                    )
                }
            }
        }
    }

    AlbumEditHost(vm, editingKey, onClose = { editingKey = null })

    if (showMerge) {
        val groups = vm.albums.filter { it.key in selected }
        MergeDialog(
            groups = groups,
            onConfirm = { name, artist, coverFrom ->
                vm.mergeAlbums(groups, name, artist, coverFrom)
                showMerge = false
                selecting = false
                selected = emptySet()
            },
            onDismiss = { showMerge = false },
        )
    }
}

@Composable
fun AlbumDetailScreen(vm: PlayerViewModel, key: String, onRekey: (String) -> Unit, onBack: () -> Unit) {
    val album = vm.albums.firstOrNull { it.key == key }
    if (album == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var editingAlbum by remember { mutableStateOf(false) }
    var editingTrack by remember { mutableStateOf<Track?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val loop = vm.albumLoops[album.key] == true
    val ctx = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Torna indietro", modifier = Modifier.size(28.dp)) }
            Text("Album", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (!selecting) {
                IconButton(onClick = { vm.addToPlaylistTracks = album.tracks }) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Aggiungi l'album a una playlist")
                }
                IconButton(onClick = { ShareHelper.share(ctx, album.tracks, if (album.unknown) "" else album.name) }) {
                    Icon(Icons.Filled.Share, contentDescription = "Condividi l'album")
                }
            }
            if (!selecting && album.tracks.size > 1) {
                IconButton(onClick = { selecting = true; picked = emptySet() }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Scegli brani da eliminare")
                }
            }
        }
        if (selecting) {
            SelectionBar(
                count = picked.size,
                total = album.tracks.size,
                onAll = { picked = if (picked.size == album.tracks.size) emptySet() else album.tracks.map { it.id }.toSet() },
                onCancel = { selecting = false; picked = emptySet() },
                onDelete = { confirmDelete = true },
                onShare = { ShareHelper.share(ctx, album.tracks.filter { it.id in picked }) },
                onAddToPlaylist = { vm.addToPlaylistTracks = album.tracks.filter { it.id in picked } },
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(
                            album.tracks.firstOrNull { it.coverPath != null } ?: album.tracks.first(),
                            Modifier.size(120.dp),
                            px = 400,
                            radius = 12.dp,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(album.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(album.artist, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val year = album.tracks.map { it.year }.firstOrNull { it > 0 }
                            Text(
                                buildString {
                                    append("${album.tracks.size} brani")
                                    if (year != null) append(" · $year")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.playAlbum(album, 0) }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Riproduci")
                        }
                        if (!album.unknown) {
                            FilterChip(
                                selected = loop,
                                onClick = { vm.setAlbumLoop(album.key, !loop) },
                                label = { Text("Ripeti disco") },
                                leadingIcon = { Icon(Icons.Filled.Repeat, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            )
                        }
                        if (!album.unknown) {
                            FilledTonalButton(onClick = { vm.startLookup(album.tracks, perTrack = false) }) {
                                Icon(Icons.Filled.TravelExplore, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Cerca online")
                            }
                        }
                        OutlinedButton(onClick = { editingAlbum = true }) {
                            Icon(Icons.Filled.Edit, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Modifica")
                        }
                    }
                    if (album.unknown) {
                        Text(
                            "Questi brani non hanno un album. Con Modifica puoi dargli un nome, un artista e una copertina; con la lente accanto a un brano lo cerchi online.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
            itemsIndexed(album.tracks, key = { _, t -> t.id }) { i, t ->
                TrackRow(
                    t = t,
                    selected = vm.currentTrack?.id == t.id,
                    showNumber = !album.unknown,
                    onClick = {
                        if (selecting) picked = if (t.id in picked) picked - t.id else picked + t.id
                        else vm.playAlbum(album, i)
                    },
                    selectMode = selecting,
                    checked = t.id in picked,
                ) {
                    if (!selecting) {
                        if (t.needsInfo) {
                            IconButton(onClick = { vm.startLookup(listOf(t), perTrack = true) }) {
                                Icon(Icons.Filled.Search, contentDescription = "Cerca online le informazioni di ${t.title}", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        IconButton(onClick = { ShareHelper.share(ctx, listOf(t), t.title) }) {
                            Icon(Icons.Filled.Share, contentDescription = "Condividi ${t.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { editingTrack = t }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Modifica ${t.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (confirmDelete) {
        val chosen = album.tracks.filter { it.id in picked }
        ConfirmDeleteDialog(
            title = if (chosen.size == 1) "Eliminare il brano?" else "Eliminare ${chosen.size} brani?",
            text = if (android.os.Build.VERSION.SDK_INT >= 30) {
                "I brani scelti vengono spostati nel cestino di Android, da cui puoi recuperarli per un certo periodo."
            } else {
                "I brani scelti vengono eliminati dal telefono e non si possono recuperare."
            },
            onConfirm = {
                confirmDelete = false
                selecting = false
                picked = emptySet()
                vm.deleteTracks(chosen)
            },
            onDismiss = { confirmDelete = false },
        )
    }
    if (editingAlbum) {
        EditAlbumDialog(
            album = album,
            onSave = { name, artist, year, toMissing, toAll, coverUri, reset ->
                editingAlbum = false
                vm.editAlbum(album.tracks, name, artist, year, toMissing, toAll, coverUri, reset, onRekey)
            },
            onDelete = {
                editingAlbum = false
                vm.deleteTracks(album.tracks)
            },
            onShare = {
                editingAlbum = false
                ShareHelper.share(ctx, album.tracks, if (album.unknown) "" else album.name)
            },
            onDismiss = { editingAlbum = false },
        )
    }
    editingTrack?.let { t ->
        EditTrackDialog(
            track = t,
            onSave = { title, artist, albumName, number ->
                editingTrack = null
                vm.editTrack(t, title, artist, albumName, number)
            },
            onDelete = {
                editingTrack = null
                vm.deleteTracks(listOf(t))
            },
            onUseAs = {
                editingTrack = null
                vm.openUseAs(t)
            },
            onShare = {
                editingTrack = null
                ShareHelper.share(ctx, listOf(t), t.title)
            },
            onAddToPlaylist = {
                editingTrack = null
                vm.addToPlaylistTracks = listOf(t)
            },
            onDismiss = { editingTrack = null },
        )
    }
}

// ---------------------------------------------------------------- ricerca online

@Composable
fun LookupHost(vm: PlayerViewModel) {
    val st = vm.lookup ?: return
    var selected by remember(st.candidates) { mutableStateOf<Candidate?>(null) }
    var overwrite by remember { mutableStateOf(true) }
    var withCover by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = { if (!st.busy) vm.closeLookup() },
        title = { Text("Cerca online") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Risultati per “${st.query}” da MusicBrainz, iTunes e Deezer",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (st.loading) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                st.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                st.candidates.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !st.busy) { selected = c; vm.selectCandidate(c) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == c, onClick = { selected = c; vm.selectCandidate(c) }, enabled = !st.busy)
                        Column(Modifier.weight(1f)) {
                            Text(
                                c.recordingTitle?.let { "$it · ${c.title}" } ?: c.title,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOfNotNull(
                                    c.source,
                                    c.artist.ifBlank { null },
                                    c.year.takeIf { it > 0 }?.toString(),
                                    c.trackCount.takeIf { it > 0 }?.let { "$it brani" },
                                    c.country.ifBlank { null },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (st.candidates.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    if (selected != null) {
                        val d = st.detail
                        when {
                            st.detailLoading -> Text(
                                "Leggo i dettagli del risultato…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            d != null -> {
                                val matched = vm.matchedCount(st)
                                Text(
                                    "Verrà applicato: “${d.title}”" +
                                        (if (d.artist.isNotBlank()) " di ${d.artist}" else "") +
                                        (if (d.year > 0) ", ${d.year}" else "") +
                                        ", ${d.tracks.size} brani." +
                                        if (!st.perTrack) " Brani riconosciuti: $matched di ${st.tracks.size}." else "",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (!st.perTrack && matched == 0) {
                                    Text(
                                        "Nessun titolo coincide: album, artista, anno e copertina vengono applicati, i titoli dei brani no.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !st.busy) { withCover = !withCover },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = withCover, onCheckedChange = { withCover = it }, enabled = !st.busy)
                        Text("Scarica anche la copertina")
                    }
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !st.busy) { overwrite = !overwrite },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = overwrite, onCheckedChange = { overwrite = it }, enabled = !st.busy)
                        Text("Sostituisci i tag già presenti")
                    }
                    Text(
                        "Dopo l'applicazione Android chiede il permesso di scrivere i dati nei file audio.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (st.busy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Scarico informazioni e copertina…")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected != null && !st.busy,
                onClick = { selected?.let { vm.applyCandidate(it, overwrite, withCover) } },
            ) { Text("Applica") }
        },
        dismissButton = {
            TextButton(enabled = !st.busy, onClick = { vm.closeLookup() }) { Text("Annulla") }
        },
    )
}

// ---------------------------------------------------------------- lettore

@Composable
fun MiniPlayer(vm: PlayerViewModel, onOpen: () -> Unit) {
    val t = vm.currentTrack ?: return
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Column {
            val frac = if (vm.durationMs > 0) vm.positionMs.toFloat() / vm.durationMs else 0f
            LinearProgressIndicator(progress = { frac.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(2.dp))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Cover(t, Modifier.size(44.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(
                        t.artist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { vm.cycleRepeat() }) {
                    val on = vm.repeatMode != Player.REPEAT_MODE_OFF
                    Icon(
                        if (vm.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = when (vm.repeatMode) {
                            Player.REPEAT_MODE_ALL -> "Ripeti tutto attivo"
                            Player.REPEAT_MODE_ONE -> "Ripeti un brano attivo"
                            else -> "Ripetizione disattivata"
                        },
                        tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { vm.togglePlay() }) {
                    Icon(
                        if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (vm.isPlaying) "Pausa" else "Riproduci",
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun PlayerScreen(vm: PlayerViewModel, onClose: () -> Unit) {
    val t = vm.currentTrack ?: return
    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Chiudi il lettore", modifier = Modifier.size(30.dp))
            }
            Text(
                "IN RIPRODUZIONE",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Cover(
            t,
            Modifier.fillMaxWidth(0.85f).aspectRatio(1f).align(Alignment.CenterHorizontally),
            px = 800,
            radius = 16.dp,
        )
        Column {
            Text(t.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                t.artist + if (t.albumMissing) "" else " · ${t.album}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        var drag by remember { mutableStateOf<Float?>(null) }
        val frac = if (vm.durationMs > 0) vm.positionMs.toFloat() / vm.durationMs else 0f
        Column {
            Slider(
                value = (drag ?: frac).coerceIn(0f, 1f),
                onValueChange = { drag = it },
                onValueChangeFinished = {
                    drag?.let { vm.seekToFraction(it) }
                    drag = null
                },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val shown = if (drag != null) (drag!! * vm.durationMs).toLong() else vm.positionMs
                Text(fmt(shown), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(fmt(vm.durationMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.toggleShuffle() }) {
                Icon(
                    Icons.Filled.Shuffle,
                    contentDescription = if (vm.shuffle) "Casuale attivo" else "Casuale disattivato",
                    tint = if (vm.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.previous() }) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "Brano precedente", modifier = Modifier.size(36.dp))
            }
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable { vm.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (vm.isPlaying) "Pausa" else "Riproduci",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(34.dp),
                )
            }
            IconButton(onClick = { vm.next() }) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Brano successivo", modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = { vm.cycleRepeat() }) {
                val on = vm.repeatMode != Player.REPEAT_MODE_OFF
                Icon(
                    if (vm.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    contentDescription = when (vm.repeatMode) {
                        Player.REPEAT_MODE_ONE -> "Ripeti questo brano"
                        Player.REPEAT_MODE_ALL -> "Ripeti tutti i brani"
                        else -> "Ripeti disattivato"
                    },
                    tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        SleepSection()
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SleepSection() {
    val mode by SleepTimer.mode.collectAsState()
    val remaining by SleepTimer.remainingMs.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "TIMER DI SPEGNIMENTO",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == 0, onClick = { SleepTimer.cancel() }, label = { Text("No") })
            listOf(15, 30, 45, 60).forEach { m ->
                FilterChip(selected = mode == m, onClick = { SleepTimer.setMinutes(m) }, label = { Text("$m min") })
            }
            FilterChip(selected = mode == -1, onClick = { SleepTimer.setEndOfTrack() }, label = { Text("Fine brano") })
        }
        when {
            mode == -1 -> Text("Si ferma alla fine di questo brano", color = MaterialTheme.colorScheme.primary)
            mode > 0 -> Text("Si ferma tra ${fmt(remaining)}", color = MaterialTheme.colorScheme.primary)
        }
    }
}
