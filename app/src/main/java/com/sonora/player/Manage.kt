package com.sonora.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.state.ToggleableState
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TimePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.Switch

// ---------------------------------------------------------------- utilità

/** Nome artista da mostrare nei campi di testo: vuoto se sconosciuto o "vari". */
fun editableArtist(a: String): String =
    if (a == Library.UNKNOWN_ARTIST || a == Library.VARIOUS_ARTISTS) "" else a

fun albumMatches(a: AlbumGroup, q: String): Boolean {
    val s = q.trim().lowercase()
    if (s.isEmpty()) return true
    if (a.name.lowercase().contains(s) || a.artist.lowercase().contains(s)) return true
    return a.tracks.any { "${it.title} ${it.artist}".lowercase().contains(s) }
}

fun artistMatches(g: ArtistGroup, q: String): Boolean {
    val s = q.trim().lowercase()
    if (s.isEmpty()) return true
    if (g.name.lowercase().contains(s)) return true
    return g.albums.any { albumMatches(it, s) }
}

/** Ricerca su una sola riga, bassa, che compare sotto l'intestazione. */
@Composable
fun CompactSearch(value: String, onChange: (String) -> Unit, placeholder: String) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focus.requestFocus()
        } catch (_: Exception) {
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = { onChange("") }, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Cancella la ricerca", modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Barra mostrata durante la selezione dei brani da eliminare. */
@Composable
fun SelectionBar(
    count: Int,
    total: Int,
    onAll: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onShare: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            if (count == 0) "Scegli i brani" else "$count selezionati",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = onAll) { Text(if (count == total && total > 0) "Nessuno" else "Tutti") }
        if (onShare != null) {
            IconButton(onClick = onShare, enabled = count > 0) {
                Icon(Icons.Filled.Share, contentDescription = "Condividi i brani scelti")
            }
        }
        if (onAddToPlaylist != null) {
            IconButton(onClick = onAddToPlaylist, enabled = count > 0) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Aggiungi a una playlist")
            }
        }
        TextButton(onClick = onCancel) { Text("Annulla") }
        Button(
            onClick = onDelete,
            enabled = count > 0,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
        ) { Text("Elimina") }
    }
}

@Composable
fun UriPreview(uri: Uri, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var bmp by remember(uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uri) {
        bmp = withContext(Dispatchers.IO) {
            try {
                val o = BitmapFactory.Options().apply { inSampleSize = 8 }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            } catch (_: Exception) {
                null
            }
        }
    }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        bmp?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Immagine scelta",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// ---------------------------------------------------------------- eliminazione e avanzamento

@Composable
fun ConfirmDeleteDialog(title: String, text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Elimina") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/** Finestre che devono comparire sopra qualsiasi schermata: ricerca online e avanzamento della scrittura. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UseAsHost(vm: PlayerViewModel) {
    val t = vm.useAsTrack ?: return
    val ctx = LocalContext.current
    var waiting by remember(t) { mutableStateOf<PlayerViewModel.UseAs?>(null) }
    var pickTime by remember(t) { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val what = waiting
        waiting = null
        if (what != null && RingtoneHelper.canWriteSettings(ctx)) {
            vm.applyUseAs(t, what)
        } else {
            vm.closeUseAs()
            vm.notice = "Permesso non concesso: il brano non è stato impostato"
        }
    }

    fun choose(what: PlayerViewModel.UseAs) {
        if (RingtoneHelper.canWriteSettings(ctx)) {
            vm.applyUseAs(t, what)
        } else {
            waiting = what
            permission.launch(RingtoneHelper.settingsIntent(ctx))
        }
    }

    if (pickTime) {
        val state = rememberTimePickerState(initialHour = 7, initialMinute = 0, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text("Ora della sveglia") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = { vm.applyUseAs(t, PlayerViewModel.UseAs.ALARM_NEW, state.hour, state.minute) }) {
                    Text("Crea sveglia")
                }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Indietro") } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = { vm.closeUseAs() },
        title = { Text("Usa “${t.title}” come…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { choose(PlayerViewModel.UseAs.RINGTONE) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Suoneria del telefono")
                }
                TextButton(onClick = { choose(PlayerViewModel.UseAs.ALARM_DEFAULT) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Suono predefinito delle sveglie")
                }
                TextButton(onClick = { pickTime = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Nuova sveglia nell'app Orologio")
                }
                Text(
                    "Il brano viene copiato nelle cartelle Suonerie o Sveglie del telefono. Il suono predefinito vale per le sveglie che non hanno un suono scelto a mano. La nuova sveglia dipende dall'app Orologio: alcune ignorano il suono richiesto.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { vm.closeUseAs() }) { Text("Annulla") } },
    )
}

@Composable
fun Overlays(vm: PlayerViewModel) {
    AddToPlaylistDialog(vm)
    LookupHost(vm)
    UseAsHost(vm)
    val progress = vm.writeProgress
    if (progress != null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Scrittura nei file") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(progress)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        "Non chiudere l'app finché non ha finito.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {},
        )
    }
    val report = vm.writeReport
    if (report != null) {
        AlertDialog(
            onDismissRequest = { vm.dismissReport() },
            title = { Text("Brani non scritti nei file") },
            text = {
                Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Le correzioni di questi brani restano nell'app. Formati come WAV, OPUS e AAC grezzo non possono contenere i tag.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    report.take(60).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    if (report.size > 60) Text("… e altri ${report.size - 60}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { vm.dismissReport() }) { Text("Ok") } },
        )
    }
}

// ---------------------------------------------------------------- unione album

@Composable
fun MergeDialog(
    groups: List<AlbumGroup>,
    onConfirm: (name: String, artist: String, coverFrom: AlbumGroup?) -> Unit,
    onDismiss: () -> Unit,
) {
    val known = groups.filter { !it.unknown }
    var target by remember { mutableStateOf(known.firstOrNull()) }
    var name by remember { mutableStateOf(known.firstOrNull()?.name ?: "") }
    var artist by remember { mutableStateOf(known.firstOrNull()?.let { editableArtist(it.artist) } ?: "") }
    var useCover by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unisci album") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${groups.size} album, ${groups.sumOf { it.tracks.size }} brani. " +
                        "Nome, artista e copertina scelti qui verranno applicati a tutti i brani.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (known.isNotEmpty()) {
                    Text("Prendi come base:", fontWeight = FontWeight.Medium)
                }
                known.forEach { g ->
                    val choose = {
                        target = g
                        name = g.name
                        artist = editableArtist(g.artist)
                    }
                    Row(Modifier.fillMaxWidth().clickable { choose() }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = target == g, onClick = { choose() })
                        Column(Modifier.weight(1f)) {
                            Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text(
                                "${g.artist} · ${g.tracks.size} brani",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome dell'album finale") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artista dell'album") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                target?.let { t ->
                    Row(
                        Modifier.fillMaxWidth().clickable { useCover = !useCover },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = useCover, onCheckedChange = { useCover = it })
                        Text("Usa la copertina di “${t.name}” per tutti i brani")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name, artist, if (useCover) target else null) },
            ) { Text("Unisci") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

// ---------------------------------------------------------------- modifica manuale

@Composable
fun EditAlbumDialog(
    album: AlbumGroup,
    onSave: (name: String, artist: String, year: Int?, artistToMissing: Boolean, artistToAll: Boolean, coverUri: Uri?, resetCover: Boolean) -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(if (album.unknown) "" else album.name) }
    var artist by remember { mutableStateOf(editableArtist(album.artist)) }
    var year by remember { mutableStateOf(album.tracks.map { it.year }.firstOrNull { it > 0 }?.toString() ?: "") }
    var artistToMissing by remember { mutableStateOf(true) }
    var artistToAll by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Uri?>(null) }
    var reset by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            picked = u
            reset = false
        }
    }
    val rep = album.tracks.firstOrNull { it.coverPath != null } ?: album.tracks.first()
    val hasCustomCover = album.tracks.any { it.coverPath != null }
    val anyArtistMissing = album.tracks.any { it.artistMissing }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifica album") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val p = picked
                    when {
                        p != null -> UriPreview(p, Modifier.size(88.dp))
                        reset -> Cover(rep.copy(coverPath = null), Modifier.size(88.dp), px = 300, radius = 8.dp)
                        else -> Cover(rep, Modifier.size(88.dp), px = 300, radius = 8.dp)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton(onClick = { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }) {
                            Text(if (picked == null) "Scegli JPG o PNG" else "Cambia immagine")
                        }
                        if (picked != null) {
                            TextButton(onClick = { picked = null }) { Text("Togli la scelta") }
                        } else if (hasCustomCover && !reset) {
                            TextButton(onClick = { reset = true }) { Text("Ripristina originale") }
                        } else if (reset) {
                            Text("Tornerà quella dei file", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome dell'album") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artista dell'album") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = year,
                    onValueChange = { year = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text("Anno") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (anyArtistMissing) {
                    Row(
                        Modifier.fillMaxWidth().clickable { artistToMissing = !artistToMissing },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = artistToMissing, onCheckedChange = { artistToMissing = it })
                        Text("Usa questo artista anche per i brani che ne sono senza")
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable { artistToAll = !artistToAll },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = artistToAll, onCheckedChange = { artistToAll = it })
                    Text("Scrivi questo artista su ogni brano, al posto di quello che hanno ora")
                }
                Text(
                    "I campi vuoti restano invariati. Le modifiche valgono per tutti i ${album.tracks.size} brani e vengono scritte nei file audio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onShare) { Text("Condividi l'album…") }
                TextButton(
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Elimina album")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(name, artist, year.toIntOrNull()?.takeIf { it in 1000..2999 }, artistToMissing, artistToAll, picked, reset)
            }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = "Eliminare l'album?",
            text = if (android.os.Build.VERSION.SDK_INT >= 30) {
                "I ${album.tracks.size} brani di “${album.name}” vengono spostati nel cestino di Android, " +
                    "da cui puoi recuperarli per un certo periodo."
            } else {
                "I ${album.tracks.size} brani di “${album.name}” vengono eliminati dal telefono e non si possono recuperare."
            },
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
fun EditTrackDialog(
    track: Track,
    onSave: (title: String, artist: String, album: String, trackNo: Int?) -> Unit,
    onDelete: () -> Unit,
    onUseAs: () -> Unit,
    onShare: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf(track.title) }
    var artist by remember { mutableStateOf(if (track.artistMissing) "" else track.artist) }
    var album by remember { mutableStateOf(if (track.albumMissing) "" else track.album) }
    var number by remember { mutableStateOf(if (track.trackNo > 0) track.trackNo.toString() else "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifica brano") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Titolo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artista") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Album") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it.filter { c -> c.isDigit() }.take(3) },
                    label = { Text("Numero del brano") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "I campi vuoti restano invariati. Le modifiche vengono scritte nel file audio. La copertina si cambia dalla modifica dell'album.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onAddToPlaylist) { Text("Aggiungi a una playlist…") }
                TextButton(onClick = onShare) { Text("Condividi il brano…") }
                TextButton(onClick = onUseAs) { Text("Usa come suoneria o sveglia…") }
                TextButton(
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Elimina brano")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, artist, album, number.toIntOrNull()?.takeIf { it > 0 }) }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = "Eliminare il brano?",
            text = if (android.os.Build.VERSION.SDK_INT >= 30) {
                "“${track.title}” viene spostato nel cestino di Android, da cui puoi recuperarlo per un certo periodo."
            } else {
                "“${track.title}” viene eliminato dal telefono e non si può recuperare."
            },
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Mostra la finestra di modifica dell'album con la chiave data, se presente. */
@Composable
fun AlbumEditHost(
    vm: PlayerViewModel,
    key: String?,
    onClose: () -> Unit,
    onRekey: (String) -> Unit = {},
) {
    val album = key?.let { k -> vm.albums.firstOrNull { it.key == k } } ?: return
    val ctx = LocalContext.current
    EditAlbumDialog(
        album = album,
        onSave = { name, artist, year, toMissing, toAll, coverUri, reset ->
            onClose()
            vm.editAlbum(album.tracks, name, artist, year, toMissing, toAll, coverUri, reset, onRekey)
        },
        onDelete = {
            onClose()
            vm.deleteTracks(album.tracks)
        },
        onShare = {
            onClose()
            ShareHelper.share(ctx, album.tracks, if (album.unknown) "" else album.name)
        },
        onDismiss = onClose,
    )
}

// ---------------------------------------------------------------- artisti

/** Foto dell'artista. Mentre non c'è, o se non si trova, mostra la copertina di un suo album. */
@Composable
fun ArtistAvatar(artist: ArtistGroup, size: Dp) {
    val ctx = LocalContext.current
    var bmp by remember(artist.name) { mutableStateOf(ArtistImages.peek(artist.name)) }
    LaunchedEffect(artist.name) {
        if (bmp == null) bmp = ArtistImages.get(ctx, artist.name)
    }
    val b = bmp
    if (b != null) {
        Image(
            bitmap = b.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape),
        )
    } else {
        Cover(
            track = artist.albums.firstOrNull()?.tracks?.firstOrNull(),
            modifier = Modifier.size(size),
            px = 128,
            radius = size / 2,
        )
    }
}

@Composable
fun ArtistsScreen(
    vm: PlayerViewModel,
    listState: LazyListState,
    query: String,
    onQueryChange: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val filtered = remember(vm.artists, query) { vm.artists.filter { artistMatches(it, query) } }
    val letters = remember(filtered) { filtered.map { Library.indexLetter(it.name) } }
    Column(Modifier.fillMaxSize()) {
        Header(
            "Artisti",
            if (vm.artists.isEmpty()) null else "${filtered.size} artisti",
            search = SearchSpec(query, onQueryChange, "Cerca artista, album o brano"),
        )
        when {
            vm.artists.isEmpty() -> EmptyNote("Gli artisti compaiono qui quando la libreria è caricata.")
            filtered.isEmpty() -> EmptyNote("Nessun risultato per “$query”.")
            else -> FastScrollLazyColumn(listState, letters, Modifier.fillMaxSize()) {
                itemsIndexed(filtered, key = { _, g -> g.key }) { _, g ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(g.key) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ArtistAvatar(g, 48.dp)
                        Column(Modifier.weight(1f)) {
                            Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text(
                                "${g.albums.size} album · ${g.trackCount} brani",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    vm: PlayerViewModel,
    key: String,
    listState: LazyListState,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
) {
    var editingKey by remember { mutableStateOf<String?>(null) }
    val artist = vm.artists.firstOrNull { it.key == key }
    if (artist == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Torna agli artisti", modifier = Modifier.size(28.dp))
            }
            Text("Artisti", style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ArtistAvatar(artist, 72.dp)
                Column {
                    Text(artist.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "${artist.albums.size} album · ${artist.trackCount} brani",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row {
                Button(onClick = { vm.playFrom(artist.albums.flatMap { it.tracks }, 0) }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Riproduci tutto")
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            itemsIndexed(artist.albums, key = { _, a -> a.key }) { _, a ->
                AlbumRow(a, onClick = { onOpenAlbum(a.key) }, onEdit = { editingKey = a.key })
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    AlbumEditHost(vm, editingKey, onClose = { editingKey = null })
}


// ---------------------------------------------------------------- impostazioni

@Composable
fun SettingsDialog(
    manualCount: Int,
    onForgetManual: () -> Unit,
    onFoldersChanged: () -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) onExportBackup(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportBackup(uri)
    }
    val version = remember {
        try {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            "${info.versionName} (${info.longVersionCode})"
        } catch (_: Exception) {
            "non disponibile"
        }
    }
    var showFolders by remember { mutableStateOf(false) }
    var excludedCount by remember { mutableStateOf(Library.excluded(ctx).size) }
    if (showFolders) {
        FoldersDialog(
            onDismiss = { changed ->
                showFolders = false
                excludedCount = Library.excluded(ctx).size
                if (changed) onFoldersChanged()
            },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Impostazioni") },
        text = {
            var images by remember { mutableStateOf(ArtistImages.enabled(ctx)) }
            var confirmForget by remember { mutableStateOf(false) }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Versione dell'app", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Sonora $version", style = MaterialTheme.typography.bodyLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Foto degli artisti da Internet", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Cerca su Deezer il nome dell'artista e salva la foto sul telefono. Se è spento, si usa la copertina di un album.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = images, onCheckedChange = { images = it; ArtistImages.setEnabled(ctx, it) })
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Cartelle della musica", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (excludedCount == 0) "Di default vengono lette tutte le cartelle con musica."
                        else "Cartelle escluse: $excludedCount.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { showFolders = true }) { Text("Scegli le cartelle") }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Copia di sicurezza", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Salva in un file le tue modifiche a mano, le copertine, le playlist e le impostazioni, oppure rimettile da un file salvato.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { exportLauncher.launch("Sonora-copia.zip") }) { Text("Salva la copia") }
                        TextButton(onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) { Text("Ripristina") }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Le tue modifiche a mano", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Quello che scrivi a mano ha sempre la precedenza: né la ricerca online né Android lo cambiano. Brani con modifiche tue: $manualCount.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (manualCount > 0) {
                        if (confirmForget) {
                            Text("Tornano i dati scritti nei file. Vuoi continuare?", style = MaterialTheme.typography.bodySmall)
                            Row {
                                TextButton(onClick = { confirmForget = false; onForgetManual() }) { Text("Sì, dimentica") }
                                TextButton(onClick = { confirmForget = false }) { Text("Annulla") }
                            }
                        } else {
                            TextButton(onClick = { confirmForget = true }) { Text("Dimentica le mie modifiche") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Chiudi") } },
    )
}


private data class FolderRow(val path: String, val name: String, val depth: Int, val count: Int, val expandable: Boolean)

private fun folderRows(counts: Map<String, Int>, expanded: Set<String>): List<FolderRow> {
    val out = ArrayList<FolderRow>()
    fun walk(prefix: String, depth: Int) {
        val names = counts.keys
            .filter { it.startsWith(prefix) && it.length > prefix.length }
            .map { it.substring(prefix.length).substringBefore('/') }
            .distinct()
            .sortedBy { it.lowercase() }
        for (n in names) {
            val p = "$prefix$n/"
            val total = counts.filterKeys { it.startsWith(p) }.values.sum()
            val sub = counts.keys.any { it.startsWith(p) && it.length > p.length }
            out.add(FolderRow(p, n, depth, total, sub))
            if (p in expanded) walk(p, depth + 1)
        }
    }
    walk("", 0)
    return out
}

/** Scelta delle cartelle da cui leggere la musica. Una cartella tolta esclude anche le sue sottocartelle. */
@Composable
fun FoldersDialog(onDismiss: (changed: Boolean) -> Unit) {
    val ctx = LocalContext.current
    var counts by remember { mutableStateOf<Map<String, Int>?>(null) }
    var excluded by remember { mutableStateOf(Library.excluded(ctx)) }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    var changed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        counts = withContext(Dispatchers.IO) { Library.folders(ctx) }
    }

    fun update(next: Set<String>) {
        excluded = next
        Library.setExcluded(ctx, next)
        changed = true
    }

    AlertDialog(
        onDismissRequest = { onDismiss(changed) },
        title = { Text("Cartelle della musica") },
        text = {
            val data = counts
            if (data == null) {
                Text("Sto cercando le cartelle…")
            } else if (data.isEmpty()) {
                Text("Non ho trovato cartelle con musica.")
            } else {
                val rows = remember(data, expanded) { folderRows(data, expanded) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Togli la spunta alle cartelle che non contengono musica, per esempio le note vocali di WhatsApp. I file restano dove sono, solo Sonora li ignora.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        items(rows, key = { it.path }) { r ->
                            val selfExcluded = r.path in excluded
                            val covered = excluded.any { r.path.startsWith(it) }
                            val ancestorExcluded = covered && !selfExcluded
                            val partial = !covered && excluded.any { it.startsWith(r.path) }
                            val state = when {
                                covered -> ToggleableState.Off
                                partial -> ToggleableState.Indeterminate
                                else -> ToggleableState.On
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(start = (r.depth * 16).dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TriStateCheckbox(
                                    state = state,
                                    enabled = !ancestorExcluded,
                                    onClick = {
                                        if (selfExcluded) {
                                            update(excluded - r.path)
                                        } else {
                                            update(excluded.filterNot { it.startsWith(r.path) }.toSet() + r.path)
                                        }
                                    },
                                )
                                Column(
                                    Modifier.weight(1f).clickable(enabled = r.expandable) {
                                        expanded = if (r.path in expanded) expanded - r.path else expanded + r.path
                                    },
                                ) {
                                    Text(
                                        (if (r.expandable) (if (r.path in expanded) "▾ " else "▸ ") else "") + r.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${r.count} brani",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(changed) }) { Text("Fatto") } },
        dismissButton = {
            if (excluded.isNotEmpty()) TextButton(onClick = { update(emptySet()) }) { Text("Includi tutte") }
        },
    )
}
