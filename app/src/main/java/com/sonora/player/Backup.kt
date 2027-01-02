package com.sonora.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Copia di sicurezza in un unico file ZIP: correzioni a mano, copertine, playlist e impostazioni.
 * Serve anche per passare da un'installazione all'altra (per esempio quando cambia l'identificativo dell'app).
 */
object Backup {

    private const val PREFS = "sonora"

    fun export(ctx: Context, out: OutputStream) {
        val dir = ctx.filesDir
        ZipOutputStream(out.buffered()).use { zip ->
            fun put(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            val covers = LinkedHashSet<File>()
            for (name in listOf("overrides.json", "manual.json")) {
                val f = File(dir, name)
                if (!f.exists()) continue
                val root = JSONObject(f.readText())
                for (k in root.keys()) {
                    val o = root.getJSONObject(k)
                    val c = o.optString("cover")
                    if (c.isNotEmpty()) {
                        val cf = File(c)
                        if (cf.exists()) {
                            covers.add(cf)
                            o.put("cover", cf.name)
                        } else {
                            o.remove("cover")
                        }
                    }
                }
                put(name, root.toString().toByteArray(Charsets.UTF_8))
            }
            for (cf in covers) {
                zip.putNextEntry(ZipEntry("covers/" + cf.name))
                cf.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            val pl = File(dir, "playlists.json")
            if (pl.exists()) put("playlists.json", pl.readBytes())

            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val pj = JSONObject()
            for ((k, v) in prefs.all) {
                val e = JSONObject()
                when (v) {
                    is Boolean -> e.put("t", "b").put("v", v)
                    is Int -> e.put("t", "i").put("v", v)
                    is Long -> e.put("t", "l").put("v", v)
                    is Float -> e.put("t", "f").put("v", v.toDouble())
                    is String -> e.put("t", "s").put("v", v)
                    is Set<*> -> e.put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                    else -> continue
                }
                pj.put(k, e)
            }
            put("prefs.json", pj.toString().toByteArray(Charsets.UTF_8))

            val version = try {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
            } catch (_: Exception) {
                ""
            }
            put("info.json", JSONObject().put("app", "Sonora").put("version", version).toString().toByteArray(Charsets.UTF_8))
        }
    }

    /** Aggiunge il contenuto della copia a quello che c'è già (a parità di brano o playlist vince la copia). */
    fun import(ctx: Context, input: InputStream): String {
        val dir = ctx.filesDir
        val coversDir = File(dir, "covers").apply { mkdirs() }
        val entries = HashMap<String, ByteArray>()
        ZipInputStream(input.buffered()).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (!e.isDirectory) {
                    val bytes = zip.readBytes()
                    if (e.name.startsWith("covers/")) {
                        val n = File(e.name).name
                        if (n.isNotEmpty() && !n.contains("..")) File(coversDir, n).writeBytes(bytes)
                    } else {
                        entries[e.name] = bytes
                    }
                }
                zip.closeEntry()
                e = zip.nextEntry
            }
        }
        val info = entries["info.json"]?.let { JSONObject(String(it, Charsets.UTF_8)) }
        if (info == null || info.optString("app") != "Sonora") throw IOException("Non è una copia di Sonora")

        var edits = 0
        for (name in listOf("overrides.json", "manual.json")) {
            val imported = entries[name]?.let { JSONObject(String(it, Charsets.UTF_8)) } ?: continue
            val f = File(dir, name)
            val cur = try {
                if (f.exists()) JSONObject(f.readText()) else JSONObject()
            } catch (_: Exception) {
                JSONObject()
            }
            for (k in imported.keys()) {
                val o = imported.getJSONObject(k)
                val c = o.optString("cover")
                if (c.isNotEmpty()) {
                    val cf = File(coversDir, File(c).name)
                    if (cf.exists()) o.put("cover", cf.absolutePath) else o.remove("cover")
                }
                cur.put(k, o)
                if (name == "manual.json") edits++
            }
            val tmp = File(dir, "$name.tmp")
            tmp.writeText(cur.toString())
            tmp.renameTo(f)
        }

        var lists = 0
        entries["playlists.json"]?.let { b ->
            val imp = PlaylistStore.parse(String(b, Charsets.UTF_8))
            val cur = PlaylistStore.load(ctx)
            PlaylistStore.save(ctx, cur.filter { c -> imp.none { it.id == c.id } } + imp)
            lists = imp.size
        }

        entries["prefs.json"]?.let { b ->
            val j = JSONObject(String(b, Charsets.UTF_8))
            val ed = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            for (k in j.keys()) {
                val e = j.getJSONObject(k)
                when (e.optString("t")) {
                    "b" -> ed.putBoolean(k, e.getBoolean("v"))
                    "i" -> ed.putInt(k, e.getInt("v"))
                    "l" -> ed.putLong(k, e.getLong("v"))
                    "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                    "s" -> ed.putString(k, e.getString("v"))
                    "ss" -> {
                        val a = e.getJSONArray("v")
                        ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet())
                    }
                }
            }
            ed.apply()
        }
        return "Copia importata: $edits brani con modifiche tue e $lists playlist"
    }
}
