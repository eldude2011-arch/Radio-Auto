package ro.radio.auto

import android.content.Context
import android.net.Uri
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
                .build()
        )
        .build()

    fun items(context: Context): List<MediaItem> = get(context).map { toItem(it) }
}
