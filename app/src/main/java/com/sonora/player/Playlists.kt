package com.sonora.player

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Scheda "Playlist": elenco delle playlist e, toccandone una, il suo contenuto. */
@Composable
fun PlaylistsScreen(vm: PlayerViewModel) {
    val ctx = LocalContext.current
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importPlaylist(uri, displayName(ctx, uri))
    }
    val open = vm.playlists.firstOrNull { it.id == openId }
    if (open != null) {
        BackHandler { openId = null }
        PlaylistDetailScreen(vm, open) { openId = null }
        return
    }
    if (creating) {
        NameDialog(
            title = "Nuova playlist",
            initial = "",
            confirmText = "Crea",
            onDismiss = { creating = false },
        ) { name ->
            creating = false
            openId = vm.createPlaylist(name)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header("Playlist", "${vm.playlists.size} playlist") {
            IconButton(onClick = { creating = true }) { Icon(Icons.Filled.Add, contentDescription = "Nuova playlist") }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { creating = true }) { Text("Nuova playlist") }
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) { Text("Importa M3U") }
        }
        if (vm.playlists.isEmpty()) {
            EmptyNote("Non hai ancora playlist. Creane una qui, oppure scegli dei brani e tocca l'icona «Aggiungi a una playlist».")
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(vm.playlists, key = { _, p -> p.id }) { _, p ->
                    Row(
                        Modifier.fillMaxWidth().clickable { openId = p.id }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (p.items.size == 1) "1 brano" else "${p.items.size} brani",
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

private fun displayName(ctx: android.content.Context, uri: Uri): String = try {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: "Playlist importata"
} catch (_: Exception) {
    "Playlist importata"
}

@Composable
private fun PlaylistDetailScreen(vm: PlayerViewModel, p: Playlist, onBack: () -> Unit) {
    val found = vm.resolvePlaylist(p)
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri != null) vm.exportPlaylist(p, uri)
    }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (renaming) {
        NameDialog("Rinomina la playlist", p.name, "Salva", { renaming = false }) { name ->
            renaming = false
            vm.renamePlaylist(p.id, name)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Eliminare la playlist?") },
            text = { Text("Viene tolta solo la playlist «${p.name}»: i brani restano sul telefono.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deletePlaylist(p.id); onBack() }) { Text("Elimina") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annulla") } },
        )
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Torna indietro") }
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (p.items.size == 1) "1 brano" else "${p.items.size} brani",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Altre azioni") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Rinomina") }, onClick = { menu = false; renaming = true })
                    DropdownMenuItem(
                        text = { Text("Esporta come M3U") },
                        onClick = { menu = false; exportLauncher.launch(p.name.replace('/', '-') + ".m3u") },
                    )
                    DropdownMenuItem(text = { Text("Elimina la playlist") }, onClick = { menu = false; confirmDelete = true })
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.playPlaylist(p, 0, false) }, enabled = found.any { it != null }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Riproduci")
            }
            OutlinedButton(onClick = { vm.playPlaylist(p, -1, true) }, enabled = found.any { it != null }) {
                Icon(Icons.Filled.Shuffle, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Casuale")
            }
        }
        if (p.items.isEmpty()) {
            EmptyNote("La playlist è vuota. Nella scheda Brani tocca un brano, poi «Aggiungi a una playlist», oppure scegli più brani con le caselle.")
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(p.items, key = { i, it -> "$i-${it.id}" }) { i, item ->
                    val t = found.getOrNull(i)
                    val controls: @Composable () -> Unit = {
                        IconButton(onClick = { vm.moveInPlaylist(p.id, i, i - 1) }, enabled = i > 0) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Sposta su", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.moveInPlaylist(p.id, i, i + 1) }, enabled = i < p.items.size - 1) {
                            Icon(Icons.Filled.ArrowDownward, contentDescription = "Sposta giù", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.removeFromPlaylist(p.id, i) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Togli dalla playlist", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (t != null) {
                        TrackRow(
                            t = t,
                            selected = vm.currentTrack?.id == t.id,
                            onClick = { vm.playPlaylist(p, i, false) },
                            trailing = controls,
                        )
                    } else {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "Non trovato sul telefono",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            controls()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NameDialog(title: String, initial: String, confirmText: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Nome") },
                keyboardOptions = KeyboardOptions.Default,
            )
        },
        confirmButton = { TextButton(onClick = { onOk(name) }, enabled = name.isNotBlank()) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/** Finestra per scegliere a quale playlist aggiungere i brani in attesa (vm.addToPlaylistTracks). */
@Composable
fun AddToPlaylistDialog(vm: PlayerViewModel) {
    val list = vm.addToPlaylistTracks ?: return
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        NameDialog("Nuova playlist", "", "Crea e aggiungi", { creating = false }) { name ->
            creating = false
            vm.addToPlaylistTracks = null
            vm.createPlaylist(name, list)
            vm.notice = "Creata «${name.trim()}» con ${list.size} " + if (list.size == 1) "brano" else "brani"

        }
        return
    }
    AlertDialog(
        onDismissRequest = { vm.addToPlaylistTracks = null },
        title = { Text(if (list.size == 1) "Aggiungi a una playlist" else "Aggiungi ${list.size} brani a una playlist") },
        text = {
            LazyColumn {
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { creating = true }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Nuova playlist…", color = MaterialTheme.colorScheme.primary)
                    }
                }
                itemsIndexed(vm.playlists, key = { _, p -> p.id }) { _, p ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            vm.addToPlaylistTracks = null
                            vm.addToPlaylist(p.id, list)
                        }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null)
                        Column(Modifier.weight(1f)) {
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (p.items.size == 1) "1 brano" else "${p.items.size} brani",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { vm.addToPlaylistTracks = null }) { Text("Annulla") } },
    )
}
