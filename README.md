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

## Funzioni
- Libreria letta da MediaStore, con ricerca per titolo, artista e album.
- Riproduzione in background con notifica e controlli nella schermata di blocco.
- Casuale, ripeti (tutti / un brano), timer di spegnimento (15, 30, 45, 60 minuti o fine brano) con dissolvenza.
- Album: raggruppati per nome, con indicazione dei brani a cui mancano dati.
- Ricerca online: da un album o da un singolo brano, cerca su MusicBrainz, propone i risultati e,
  alla conferma, completa titolo, artista, album, anno e scarica la copertina da Cover Art Archive.
  Per impostazione predefinita compila solo i dati mancanti; si può scegliere di sostituire anche quelli presenti.

## Dove finiscono le modifiche
Tag e copertine corretti restano nella memoria dell'app (`overrides.json` e cartella `covers`)
e vengono applicati sopra i dati dei file. I file audio non vengono modificati.
Se disinstalli l'app, le correzioni si perdono.

## Note
- MusicBrainz accetta una richiesta al secondo: l'app le distanzia da sola.
- Se vuoi pubblicare l'app, cambia lo User-Agent in `OnlineMetadata.kt` aggiungendo un tuo contatto,
  come richiesto dalle regole di MusicBrainz.
