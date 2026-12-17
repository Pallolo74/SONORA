package com.sonora.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Foto degli artisti. Si cercano su Deezer, che non richiede chiavi, si salvano sul telefono
 * e si mostrano al posto della lettera. Se un artista non si trova, il risultato negativo
 * viene ricordato per 30 giorni per non riprovare a ogni apertura.
 */
object ArtistImages {

    private const val PREFS = "sonora"
    private const val KEY_ENABLED = "artistImages"
    private const val MISS_DAYS = 30L
    private val memory = LruCache<String, Bitmap>(60)
    private val limit = Semaphore(2)

    fun enabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply()
    }

    /** Solo dalla memoria: veloce, adatta alla composizione. */
    fun peek(artist: String): Bitmap? = memory.get(norm(artist))

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun fileName(artist: String): String {
        val d = MessageDigest.getInstance("SHA-1").digest(norm(artist).toByteArray())
        return d.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "artists").apply { mkdirs() }

    private fun skip(artist: String) =
        norm(artist).isEmpty() || artist == Library.UNKNOWN_ARTIST || artist == Library.VARIOUS_ARTISTS

    /** Foto dell'artista: dalla memoria, dal disco o, se abilitato, da Internet. */
    suspend fun get(ctx: Context, artist: String): Bitmap? = withContext(Dispatchers.IO) {
        if (skip(artist)) return@withContext null
        val key = norm(artist)
        memory.get(key)?.let { return@withContext it }

        val base = fileName(artist)
        val image = File(dir(ctx), "$base.jpg")
        if (image.exists()) {
            BitmapFactory.decodeFile(image.path)?.let {
                memory.put(key, it)
                return@withContext it
            }
        }
        if (!enabled(ctx)) return@withContext null

        val miss = File(dir(ctx), "$base.none")
        if (miss.exists() && System.currentTimeMillis() - miss.lastModified() < MISS_DAYS * 86_400_000L) {
            return@withContext null
        }

        try {
            limit.withPermit {
                val url = findPictureUrl(artist)
                val bytes = if (url != null) OnlineMetadata.httpGet(url) else null
                if (bytes == null) {
                    miss.writeText("x")
                    return@withContext null
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp == null) {
                    miss.writeText("x")
                    return@withContext null
                }
                image.writeBytes(bytes)
                miss.delete()
                memory.put(key, bmp)
                bmp
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Rete assente o servizio non raggiungibile: si riproverà alla prossima apertura.
            null
        }
    }

    private suspend fun findPictureUrl(artist: String): String? {
        val q = URLEncoder.encode(artist, "UTF-8")
        val body = OnlineMetadata.httpGet("https://api.deezer.com/search/artist?q=$q&limit=5") ?: return null
        val data = JSONObject(String(body)).optJSONArray("data") ?: return null
        val want = norm(artist)
        for (i in 0 until data.length()) {
            val r = data.getJSONObject(i)
            if (norm(r.optString("name")) != want) continue
            val url = r.optString("picture_big").ifBlank { r.optString("picture_medium") }
            // Senza foto Deezer restituisce un indirizzo con il percorso vuoto.
            if (url.isNotBlank() && !url.contains("/artist//")) return url
        }
        return null
    }

    /** Dimentica le foto salvate, per riscaricarle. */
    fun clear(ctx: Context) {
        memory.evictAll()
        dir(ctx).listFiles()?.forEach { it.delete() }
    }
}
