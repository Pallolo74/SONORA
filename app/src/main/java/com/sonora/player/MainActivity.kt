package com.sonora.player

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SonoraTheme { SonoraApp(vm) } }
    }
}

@Composable
fun SonoraApp(vm: PlayerViewModel) {
    val ctx = LocalContext.current
    val audioPerm =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    val toAsk = remember {
        buildList {
            add(audioPerm)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            // Android 10: per scrivere i tag ed eliminare i file serve questo permesso, non c'è la richiesta per singolo file.
            if (Build.VERSION.SDK_INT == 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.toTypedArray()
    }

    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, audioPerm) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        granted = r[audioPerm] == true
    }

    // Richieste di Android: permesso di scrivere nei file e conferma di eliminazione.
    val intentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        vm.onIntentResult(r.resultCode == Activity.RESULT_OK)
    }
    val sender = vm.intentToLaunch
    LaunchedEffect(sender) {
        if (sender != null) {
            vm.intentConsumed()
            intentLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }

    LaunchedEffect(granted) { if (granted) vm.loadLibrary() }
    LaunchedEffect(Unit) {
        while (true) {
            vm.updatePosition()
            delay(500)
        }
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    // Posizione di scorrimento e ricerche vivono qui, così restano quando si entra in un album e si torna indietro.
    val songsState = rememberLazyListState()
    val albumsState = rememberLazyListState()
    val artistsState = rememberLazyListState()
    val artistDetailState = rememberLazyListState()
    var songsQuery by rememberSaveable { mutableStateOf("") }
    var albumsQuery by rememberSaveable { mutableStateOf("") }
    var artistsQuery by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    BackHandler(enabled = showPlayer) { showPlayer = false }
    var openArtist by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = !showPlayer && tab != 0 && openAlbum != null) { openAlbum = null }
    BackHandler(enabled = !showPlayer && tab == 2 && openAlbum == null && openArtist != null) { openArtist = null }

    val snackbar = remember { SnackbarHostState() }
    val notice = vm.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(notice)
            vm.notice = null
        }
    }

    if (!granted) {
        PermissionScreen { launcher.launch(toAsk) }
        return
    }

    if (showPlayer && vm.currentTrack != null) {
        PlayerScreen(vm) { showPlayer = false }
        Overlays(vm)
        return
    }

    if (showSettings) SettingsDialog(vm.manualEdits, { vm.forgetManualEdits() }, { vm.reloadLibrary() }, { vm.exportBackup(it) }, { vm.importBackup(it) }) { showSettings = false }

    CompositionLocalProvider(LocalOpenSettings provides { showSettings = true }) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column {
                if (vm.currentTrack != null) MiniPlayer(vm) { showPlayer = true }
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0; openAlbum = null },
                        icon = { Icon(Icons.Filled.MusicNote, contentDescription = null) },
                        label = { Text("Brani") },
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1; openAlbum = null },
                        icon = { Icon(Icons.Filled.Album, contentDescription = null) },
                        label = { Text("Album") },
                    )
                    NavigationBarItem(
                        selected = tab == 3,
                        onClick = { tab = 3; openAlbum = null },
                        icon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
                        label = { Text("Playlist") },
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2; openAlbum = null; openArtist = null },
                        icon = { Icon(Icons.Filled.Person, contentDescription = null) },
                        label = { Text("Artisti") },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())) {
            val album = openAlbum
            val artist = openArtist
            when {
                tab == 0 -> SongsScreen(vm, songsState, songsQuery) { songsQuery = it }
                tab == 3 -> PlaylistsScreen(vm)
                album != null -> AlbumDetailScreen(vm, album, onRekey = { openAlbum = it }, onBack = { openAlbum = null })
                tab == 1 -> AlbumsScreen(vm, albumsState, albumsQuery, { albumsQuery = it }) { openAlbum = it }
                artist != null -> ArtistDetailScreen(
                    vm,
                    artist,
                    artistDetailState,
                    onBack = { openArtist = null },
                    onOpenAlbum = { openAlbum = it },
                )
                else -> ArtistsScreen(vm, artistsState, artistsQuery, { artistsQuery = it }) {
                    scope.launch { artistDetailState.scrollToItem(0) }
                    openArtist = it
                }
            }
        }
    }
    }
    Overlays(vm)
}
