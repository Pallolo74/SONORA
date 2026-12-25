# Sonora: appunti di progetto per chi riprende il lavoro

Lettore musicale Android nativo (Kotlin, Jetpack Compose, Media3) di Paolo. Gratuito, senza pubblicità, senza chiavi né registrazioni.
Paolo scrive in italiano, vuole risposte semplici in italiano. Il suo Chrome traduce GitHub in italiano ("Azioni", "Artefatti"). Piano Claude gratuito: niente attività programmate, niente controllo del browser.

## Come si lavora
- Paolo raccoglie le idee ("prendi appunti") e chiede la versione quando è pronto. Non costruire prima che lo dica.
- Repo: Pallolo74/SONORA, ramo `main` = ultima versione. Ogni push su `main` compila e aggiorna la Release `latest-apk`.
- Link di installazione: https://github.com/Pallolo74/SONORA/releases/download/latest-apk/app-debug.apk (si installa sopra la versione precedente). Dal 23/12/2026 ogni versione ha anche una Release con il numero nel nome del file (`Sonora-7.3.apk`, tag `v7.3`); la pagina https://github.com/Pallolo74/SONORA/releases/latest mostra sempre l'ultima. Il numero si legge da `versionName` in `app/build.gradle.kts`.
- Firma fissa: `app/sonora-debug.jks` (alias sonora, password android). Non cambiarla, altrimenti serve disinstallare.
- Versione in `app/build.gradle.kts` (versionName / versionCode). Oggi: 7.5 (18). minSdk 29 (Android 10, es. Huawei EMUI 12): su Android 10 niente richieste per file né cestino (si scrive e si elimina direttamente con WRITE_EXTERNAL_STORAGE e requestLegacyExternalStorage), e l'artista dell'album non si legge da MediaStore (colonna solo da Android 11).
- Workflow: `build-apk.yml` (compila e pubblica), `check-v7.yml` (solo compilazione su ramo v7), `release-v7.yml` (cron una tantum, già eseguito e disattivato). Per un push senza ricompilare usare `[skip ci]` nel messaggio.
- Usare `gh api` REST (GraphQL bloccato). L'host degli artifacts e quelli di iTunes/Deezer non sono raggiungibili dalla sandbox.
- Prima di pubblicare: controllo parentesi dei file .kt e attesa dell'esito della compilazione su GitHub. Nulla è provato su telefono: dirlo sempre.

## Regola fondamentale
Ciò che Paolo scrive a mano ha SEMPRE la precedenza e nessuna funzione automatica lo deve scavalcare (ricerca online, rilettura di Android, deduzioni dell'app). Dalla 7.3 le modifiche a mano stanno in `manual.json` (MetadataStore.getManual/lockManual), restano dopo la scrittura nei file, si applicano per ultime in Library.load e `doApply` salta i campi scritti a mano. L'unico modo per annullarle è il pulsante "Dimentica le mie modifiche" nelle impostazioni. Ogni nuova funzione che cambia i tag deve rispettarla.

## Codice (app/src/main/java/com/sonora/player/)
- Library.kt: lettura da MediaStore (default: tutta la musica; dalla 7.4 si escludono cartelle dalle impostazioni, salvate in SharedPreferences "sonora" chiave excludedFolders come prefissi di RELATIVE_PATH), raggruppamento album/artisti, artista dell'album (ospiti ignorati, "Artisti vari" solo se nessuno è in metà dei brani).
- MetadataStore.kt: correzioni salvate in overrides.json; dopo la scrittura riuscita nel file la correzione viene tolta.
- TagWriter.kt: scrive i tag nei file con jaudiotagger (fork Android via JitPack). Formati scrivibili: mp3, flac, m4a/m4b/mp4, ogg/oga, wma. Non scrivibili: wav, opus, aac, ape, wv, aiff.
- OnlineMetadata.kt: MusicBrainz + Cover Art Archive + iTunes + Deezer. Il parsing di iTunes e Deezer è scritto da documentazione e mai provato con risposte reali.
- ArtistImages.kt: foto degli artisti da Deezer, in cache, con interruttore nelle impostazioni.
- PlayerViewModel.kt: stato, ricerca online (`doApply`, `matchRemote`), unione album, eliminazione, ripetizione per album.
- Ui.kt, Manage.kt: schermate e finestre. MusicService.kt, SonoraWidget.kt: riproduzione e widget. RingtoneHelper.kt, ShareHelper.kt.

## Aperti
- Risolto in 7.1: "Guè" diventava "Guč" perché i tag ID3 erano scritti in ISO-8859-1 e Android indovinava la codifica. Ora UTF-8/UTF-16. I file già scritti con la 7.0 o prima vanno riscritti: basta riscrivere l'artista su ogni brano: matita dell'album con la casella "Scrivi questo artista su ogni brano" (7.2) oppure matita del singolo brano. La matita dell'album da sola cambia solo l'artista dell'album, non quello dei brani. Idea aperta: pulsante che ripara in blocco gli MP3 già scritti.
- Idee: Wikipedia come fonte aggiuntiva (foto artisti, anno), volume (cursore, uniformazione tra brani, limite, equalizzatore: chiedere cosa intende), tema del widget, ripresa della riproduzione, ordinamento libreria.
- Google Play: serve livello API 36, chiave di rilascio, AAB firmato, informativa privacy, test chiuso per account personali. Da chiarire: account personale o società, nome e identificativo del pacchetto.
- iOS: da riscrivere, valutare dopo Google Play.
