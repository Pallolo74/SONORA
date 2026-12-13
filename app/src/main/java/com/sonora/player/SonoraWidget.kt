package com.sonora.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.io.File
import java.util.concurrent.Executors

/**
 * Widget per la schermata iniziale: copertina, titolo, artista e comandi.
 * Lo aggiorna il servizio musicale mentre l'app è aperta; se l'app viene chiusa
 * mostra "Tocca per aprire".
 */
class SonoraWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.render(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action == WidgetUpdater.ACT_PLAY || action == WidgetUpdater.ACT_NEXT || action == WidgetUpdater.ACT_PREV) {
            WidgetUpdater.command(context, action, goAsync())
        }
    }
}

object WidgetUpdater {
    const val ACT_PLAY = "com.sonora.player.WIDGET_PLAY"
    const val ACT_NEXT = "com.sonora.player.WIDGET_NEXT"
    const val ACT_PREV = "com.sonora.player.WIDGET_PREV"

    private const val PREFS = "sonora_widget"
    private val io = Executors.newSingleThreadExecutor()
    private var lastCoverId: String? = null

    /** Il servizio è in funzione: il widget mostra il brano corrente. */
    fun setActive(context: Context, active: Boolean) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("active", active).apply()
        if (!active) lastCoverId = null
        io.execute { render(app) }
    }

    /** Chiamata dal servizio a ogni cambio di brano o di stato. */
    fun update(context: Context, player: Player) {
        val app = context.applicationContext
        val item = player.currentMediaItem
        val title = item?.mediaMetadata?.title?.toString().orEmpty()
        val artist = item?.mediaMetadata?.artist?.toString().orEmpty()
        val mediaId = item?.mediaId
        val artwork = item?.mediaMetadata?.artworkUri
        val contentUri = item?.localConfiguration?.uri
        val playing = player.isPlaying
        io.execute {
            val sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val file = File(app.cacheDir, "widget_cover.jpg")
            if (mediaId != lastCoverId) {
                lastCoverId = mediaId
                val bmp = loadCover(app, artwork, contentUri)
                if (bmp != null) {
                    file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                } else {
                    file.delete()
                }
            }
            sp.edit()
                .putBoolean("active", true)
                .putString("title", title)
                .putString("artist", artist)
                .putBoolean("playing", playing)
                .apply()
            render(app)
        }
    }

    private fun loadCover(ctx: Context, artwork: Uri?, content: Uri?): Bitmap? {
        val raw: Bitmap? = try {
            if (artwork != null && artwork.scheme == "file") {
                BitmapFactory.decodeFile(artwork.path)
            } else if (content != null) {
                ctx.contentResolver.loadThumbnail(content, Size(256, 256), null)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
        if (raw == null) return null
        return if (raw.width > 256 || raw.height > 256) {
            val f = 256f / maxOf(raw.width, raw.height)
            Bitmap.createScaledBitmap(raw, (raw.width * f).toInt().coerceAtLeast(1), (raw.height * f).toInt().coerceAtLeast(1), true)
        } else {
            raw
        }
    }

    /** Icona dei comandi disegnata con il colore chiaro, così non dipende dal tema del launcher. */
    private fun icon(ctx: Context, res: Int): Bitmap {
        val size = (32 * ctx.resources.displayMetrics.density).toInt().coerceAtLeast(48)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val d = ContextCompat.getDrawable(ctx, res)?.mutate() ?: return bmp
        d.setTint(0xFFE7EEF3.toInt())
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(bmp))
        return bmp
    }

    private fun broadcast(ctx: Context, action: String, code: Int): PendingIntent {
        val i = Intent(ctx, SonoraWidget::class.java).setAction(action)
        return PendingIntent.getBroadcast(ctx, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun render(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, SonoraWidget::class.java))
        if (ids.isEmpty()) return
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val active = sp.getBoolean("active", false)
        val title = sp.getString("title", "").orEmpty()
        val views = RemoteViews(ctx.packageName, R.layout.widget_player)

        if (active && title.isNotEmpty()) {
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, sp.getString("artist", "").orEmpty())
            val playing = sp.getBoolean("playing", false)
            views.setImageViewBitmap(R.id.widget_play, icon(ctx, if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play))
            val cover = File(ctx.cacheDir, "widget_cover.jpg")
            val bmp = if (cover.exists()) BitmapFactory.decodeFile(cover.path) else null
            if (bmp != null) views.setImageViewBitmap(R.id.widget_cover, bmp) else views.setImageViewResource(R.id.widget_cover, 0)
        } else {
            views.setTextViewText(R.id.widget_title, ctx.getString(R.string.app_name))
            views.setTextViewText(R.id.widget_artist, ctx.getString(R.string.widget_idle))
            views.setImageViewBitmap(R.id.widget_play, icon(ctx, R.drawable.ic_widget_play))
            views.setImageViewResource(R.id.widget_cover, 0)
        }
        views.setImageViewBitmap(R.id.widget_prev, icon(ctx, R.drawable.ic_widget_prev))
        views.setImageViewBitmap(R.id.widget_next, icon(ctx, R.drawable.ic_widget_next))

        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.widget_root, open)
        views.setOnClickPendingIntent(R.id.widget_prev, broadcast(ctx, ACT_PREV, 1))
        views.setOnClickPendingIntent(R.id.widget_play, broadcast(ctx, ACT_PLAY, 2))
        views.setOnClickPendingIntent(R.id.widget_next, broadcast(ctx, ACT_NEXT, 3))
        mgr.updateAppWidget(ids, views)
    }

    /** Esegue un comando dei pulsanti del widget collegandosi al servizio musicale. */
    fun command(ctx: Context, action: String, pending: BroadcastReceiver.PendingResult) {
        val app = ctx.applicationContext
        val token = SessionToken(app, ComponentName(app, MusicService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            try {
                val c = future.get()
                when (action) {
                    ACT_PLAY -> when {
                        c.mediaItemCount == 0 -> try {
                            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {
                        }
                        c.isPlaying -> c.pause()
                        else -> c.play()
                    }
                    ACT_NEXT -> c.seekToNextMediaItem()
                    ACT_PREV -> if (c.currentPosition > 3000) c.seekTo(0) else c.seekToPreviousMediaItem()
                }
                // Si attende un attimo, così il comando arriva al servizio prima di scollegarsi.
                Handler(Looper.getMainLooper()).postDelayed({
                    c.release()
                    pending.finish()
                }, 800)
            } catch (_: Exception) {
                pending.finish()
            }
        }, ContextCompat.getMainExecutor(app))
    }
}
