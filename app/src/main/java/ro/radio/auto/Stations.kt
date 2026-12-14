package ro.radio.auto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lista de posturi, într-un fișier M3U (același format ca în VLC).
 *
 * De unde vine: întâi copia descărcată ultima dată de pe GitHub, altfel lista inclusă în aplicație.
 * La fiecare pornire se încearcă descărcarea listei noi, ca linkurile să se poată schimba
 * fără o versiune nouă a aplicației.
 */
object Stations {

    /** Lista de pe GitHub (fișierul stations.m3u din repository). */
    const val REMOTE_URL = "https://raw.githubusercontent.com/eldude2011-arch/Radio-Auto/main/stations.m3u"

    data class Station(val id: String, val name: String, val url: String)

    private const val CACHE = "stations.m3u"

    @Volatile
    private var cached: List<Station>? = null

    fun get(context: Context): List<Station> =
        cached ?: load(context).also { cached = it }

    private fun load(context: Context): List<Station> {
        val file = File(context.filesDir, CACHE)
        if (file.exists()) {
            val fromCache = parse(file.readText())
            if (fromCache.isNotEmpty()) return fromCache
        }
        return parse(context.assets.open(CACHE).bufferedReader().use { it.readText() })
    }

    /** Descarcă lista nouă. Întoarce true dacă s-a schimbat ceva. Se apelează pe un fir separat. */
    fun refresh(context: Context): Boolean {
        return try {
            // parametrul t ocolește copia veche din cache-ul GitHub
            val conn = URL("$REMOTE_URL?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.useCaches = false
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val list = parse(text)
            if (list.isEmpty() || list == get(context)) return false
            File(context.filesDir, CACHE).writeText(text)
            cached = list
            true
        } catch (_: Exception) {
            false      // fără internet sau repository indisponibil: rămâne lista de până acum
        }
    }

    /** #EXTINF:-1,Nume  urmat pe rândul următor de adresa stream-ului. */
    fun parse(text: String): List<Station> {
        val out = mutableListOf<Station>()
        var name: String? = null
        for (raw in text.lines()) {
            val line = raw.trim().removePrefix("﻿")
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> name = line.substringAfter(',', "").trim()
                line.isEmpty() || line.startsWith("#") -> {}
                line.startsWith("http://") || line.startsWith("https://") -> {
                    val n = name?.ifEmpty { null } ?: line
                    out += Station(idFor(n), n, line)
                    name = null
                }
            }
        }
        return out
    }

    /** Id stabil după nume, ca „ultimul post ascultat” să rămână valabil când se schimbă linkul. */
    private fun idFor(name: String) = "st_" + name.lowercase().replace(Regex("[^a-z0-9]+"), "_")

    // ---------- pentru Media3 / Android Auto ----------

    const val ROOT_ID = "root"

    fun rootItem(): MediaItem = MediaItem.Builder()
        .setMediaId(ROOT_ID)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle("Radio")
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                .setExtras(gridExtras())
                .build()
        )
        .build()

    fun toItem(s: Station): MediaItem = MediaItem.Builder()
        .setMediaId(s.id)
        .setUri(Uri.parse(s.url))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(s.name)
                .setDisplayTitle(s.name)
                .setArtist("Live")
                .setStation(s.name)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                .setArtworkData(tile(s.name), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
        )
        .build()

    fun items(context: Context): List<MediaItem> = get(context).map { toItem(it) }

    // ---------- grila din Android Auto ----------

    private const val STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
    private const val STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
    private const val STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
    private const val STYLE_GRID = 2

    /** Cere Android Auto să arate posturile ca grilă de pătrate, nu ca listă. */
    fun gridExtras(): Bundle = Bundle().apply {
        putBoolean(STYLE_SUPPORTED, true)
        putInt(STYLE_PLAYABLE, STYLE_GRID)
        putInt(STYLE_BROWSABLE, STYLE_GRID)
    }

    private val tiles = HashMap<String, ByteArray>()

    /** Pătrat colorat cu numele postului (în loc de logo), pentru grilă și pentru ecranul de redare. */
    @Synchronized
    fun tile(name: String): ByteArray = tiles.getOrPut(name) {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val hue = ((name.hashCode() and 0x7fffffff) % 360).toFloat()
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.HSVToColor(floatArrayOf(hue, 0.65f, 0.55f)) }
        c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 36f, 36f, bg)

        // „Radio Romania Actualitati” -> 2 rânduri; numele scurte pe un rând
        val words = name.split(" ").filter { it.isNotBlank() }
        val lines = if (name.length <= 9 || words.size < 2) listOf(name) else {
            var best = listOf(name)
            var bestLen = Int.MAX_VALUE
            for (i in 1 until words.size) {
                val a = words.subList(0, i).joinToString(" ")
                val b = words.subList(i, words.size).joinToString(" ")
                val m = maxOf(a.length, b.length)
                if (m < bestLen) { bestLen = m; best = listOf(a, b) }
            }
            best
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = 100f
        }
        val maxW = size * 0.86f
        val widest = lines.maxOf { p.measureText(it) }
        val maxH = size * 0.80f / lines.size
        p.textSize = minOf(100f * maxW / widest, maxH * 0.85f, 90f)
        val fm = p.fontMetrics
        val lineH = fm.descent - fm.ascent
        var y = size / 2f - lineH * lines.size / 2f - fm.ascent
        for (l in lines) { c.drawText(l, size / 2f, y, p); y += lineH }

        val out = java.io.ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        out.toByteArray()
    }
}
