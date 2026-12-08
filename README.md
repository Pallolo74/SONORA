# Sonora

Lettore musicale Android senza pubblicità. Kotlin, Jetpack Compose, Media3.

## Come ottenere l'app
1. Installa Android Studio (versione Koala 2024.1 o più recente).
2. File > Open, scegli la cartella `Sonora`. Alla prima apertura scarica da solo Gradle e le librerie.
3. Collega il telefono con il debug USB attivo e premi Run, oppure
   Build > Build Bundle(s) / APK(s) > Build APK(s) per ottenere un APK da installare.

Requisiti: Android 10 (API 29) o successivo.

## Ottenere l'APK senza Android Studio
1. Crea un repository su GitHub e carica il contenuto di questa cartella (anche con "Add file > Upload files").
2. Apri la scheda Actions del repository: il flusso "Build APK" parte da solo a ogni caricamento
   (oppure premi "Run workflow").
3. A compilazione finita (qualche minuto) scarica l'archivio `Sonora-apk` dalla pagina dell'esecuzione,
   estrai `app-debug.apk` e installalo sul telefono (serve consentire l'installazione da fonti sconosciute).
Se la compilazione fallisce, il log dell'esecuzione contiene l'errore: mandamelo e lo correggo.

## Aggiornare da una versione precedente
Dalla versione 2 l'APK ha una firma fissa (`app/sonora-debug.jks`): gli aggiornamenti successivi si installano
sopra la versione già presente, senza disinstallare e senza perdere le correzioni.
La versione 1 era firmata con una chiave diversa: per passare alla 2 va prima disinstallata la 1.

## Funzioni
- Libreria letta da MediaStore, con ricerca per titolo, artista e album.
- Riproduzione in background con notifica e controlli nella schermata di blocco.
- Casuale, ripeti (tutti / un brano), timer di spegnimento (15, 30, 45, 60 minuti o fine brano) con dissolvenza.
- Album: raggruppati per nome, con indicazione dei brani a cui mancano dati.
- Artisti: scheda con gli album raggruppati per autore; gli album con più artisti vanno in "Artisti vari".
- Indice alfabetico sul lato destro di Brani, Album e Artisti: tocca o trascina sulle lettere per saltare.
- La posizione nella lista e la ricerca restano quando entri in un album e torni indietro.
- Matita su ogni album (anche nell'elenco di un artista) per cambiarne le informazioni e scegliere una copertina JPG o PNG dai file del telefono.
- Ricerca in ogni scheda: brani, album e artisti, anche per titolo di un brano contenuto.
- Unisci album: tasto Unisci nella scheda Album, selezioni due o più album, scegli nome, artista e copertina finali.
- Modifica manuale: da un album (nome, artista, anno, immagine dalla galleria) e da un singolo brano (titolo, artista, album, numero).
- Ricerca online: da un album o da un singolo brano, cerca su MusicBrainz, propone i risultati e,
  alla conferma, completa titolo, artista, album, anno e scarica la copertina da Cover Art Archive.
  Per impostazione predefinita compila solo i dati mancanti; si può scegliere di sostituire anche quelli presenti.

## Modifiche definitive nei file
Dalla versione 4 le correzioni (titolo, artista, album, artista dell'album, anno, numero e copertina) vengono
scritte direttamente nei file audio, quindi restano anche se disinstalli l'app o cambi telefono.
Dopo ogni modifica Android chiede il permesso di modificare quei file; alla conferma la scrittura parte da sola.
Se qualche file non si lascia scrivere, la correzione resta nell'app e compare il pulsante di salvataggio
nell'intestazione di Brani, per riprovare. Formati supportati: MP3, FLAC, M4A/AAC, OGG, WAV.
Richiede Android 11 o successivo.

## Eliminare album e brani
Dalla matita di un album o di un brano, il pulsante Elimina sposta i file nel cestino di Android, dopo la tua conferma.

## Dove finiscono le modifiche (solo se non scritte nei file)
Tag e copertine corretti restano nella memoria dell'app (`overrides.json` e cartella `covers`)
e vengono applicati sopra i dati dei file. I file audio non vengono modificati.
Se disinstalli l'app, le correzioni si perdono.

## Note
- MusicBrainz accetta una richiesta al secondo: l'app le distanzia da sola.
- Se vuoi pubblicare l'app, cambia lo User-Agent in `OnlineMetadata.kt` aggiungendo un tuo contatto,
  come richiesto dalle regole di MusicBrainz.
