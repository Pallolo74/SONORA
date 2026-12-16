package com.sonora.player

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** Invia uno o più brani tramite il menu di condivisione di Android. */
object ShareHelper {

    fun share(context: Context, tracks: List<Track>, title: String = "") {
        if (tracks.isEmpty()) return
        val uris = ArrayList<Uri>(tracks.map { it.uri })
        val intent = if (tracks.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = RingtoneHelper.mimeOf(tracks[0].ext)
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "audio/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }
        if (title.isNotBlank()) intent.putExtra(Intent.EXTRA_SUBJECT, title)
        // Il permesso di lettura va dato esplicitamente a ciascun file.
        val clip = ClipData.newRawUri("Brani", uris[0])
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        intent.clipData = clip
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(Intent.createChooser(intent, "Condividi").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) {
            Toast.makeText(context, "Impossibile aprire la condivisione", Toast.LENGTH_SHORT).show()
        }
    }
}
