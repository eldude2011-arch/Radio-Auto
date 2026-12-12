package ro.radio.auto

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors

/** Ecranul de pe telefon: câte un buton mare pentru fiecare post, plus Play / Stop jos. */
@SuppressLint("SetTextI18n")
class MainActivity : Activity() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private lateinit var list: LinearLayout
    private lateinit var nowPlaying: TextView
    private lateinit var status: TextView
    private lateinit var playBtn: Button
    private val stationButtons = mutableMapOf<String, Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        buildStationButtons()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            // notificarea cu butoanele de control (opțională, dar utilă pe ecranul blocat)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            val c = try { future.get() } catch (_: Exception) { return@addListener }
            controller = c
            c.addListener(listener)
            buildStationButtons()        // lista poate fi între timp actualizată de pe GitHub
            refresh()
        }, MoreExecutors.directExecutor())

        // la fiecare deschidere verificăm lista de pe GitHub, chiar dacă serviciul rula deja
        Thread {
            if (Stations.refresh(this)) runOnUiThread { if (!isFinishing) buildStationButtons() }
        }.start()
    }

    override fun onStop() {
        controller?.removeListener(listener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        controllerFuture = null
        super.onStop()
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    // ---------------- acțiuni ----------------

    private fun play(index: Int) {
        val c = controller ?: return
        val items = Stations.items(this)
        // toată lista, pornind de la postul ales: așa merg „următorul / anteriorul”
        c.setMediaItems(items, index, C.TIME_UNSET)
        c.prepare()
        c.play()
    }

    private fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying || c.playWhenReady) {
            c.stop()                     // la radio „pauză” nu are sens: oprim stream-ul
        } else {
            if (c.mediaItemCount == 0) { play(0); return }
            c.prepare()
            c.play()
        }
    }

    // ---------------- afișare ----------------

    private fun refresh() {
        val c = controller
        val current = c?.currentMediaItem
        val playing = c != null && c.playWhenReady
        stationButtons.forEach { (id, b) -> highlight(b, id == current?.mediaId && playing) }

        val name = current?.mediaMetadata?.station ?: current?.mediaMetadata?.title
        nowPlaying.text = name?.toString() ?: "Pick a station"
        status.text = when {
            c == null -> "Connecting…"
            c.playerError != null && playing -> "No signal, reconnecting…"
            !playing -> if (c.playerError != null) "Stopped (${errorText(c.playerError!!)})" else "Stopped"
            c.playbackState == Player.STATE_BUFFERING -> "Buffering…"
            c.playbackState == Player.STATE_READY -> songOrLive(c.mediaMetadata)
            else -> "Starting…"
        }
        playBtn.text = if (playing) "■  Stop" else "▶  Play"
    }

    /** Multe posturi trimit numele piesei; dacă nu, scrie doar „Live”. */
    private fun songOrLive(m: MediaMetadata): String {
        val t = m.title?.toString()
        return if (!t.isNullOrBlank() && t != m.station?.toString()) "♪ $t" else "● Live"
    }

    private fun errorText(e: PlaybackException) = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "no internet"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "link not working"
        else -> "error ${e.errorCodeName}"
    }

    private fun buildStationButtons() {
        list.removeAllViews()
        stationButtons.clear()
        Stations.get(this).forEachIndexed { i, s ->
            val b = button(s.name) { play(i) }.apply { textSize = 20f }
            stationButtons[s.id] = b
            list.addView(b, LinearLayout.LayoutParams(MATCH_PARENT, dp(64)).apply { bottomMargin = dp(8) })
        }
        refresh()
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121212.toInt())
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(TextView(this).apply {
            text = "Radio Auto"
            textSize = 22f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 0, 0, dp(12))
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        // jos: ce cântă acum + Play/Stop
        nowPlaying = TextView(this).apply { textSize = 18f; setTextColor(0xFFFFFFFF.toInt()); maxLines = 1 }
        status = TextView(this).apply { textSize = 14f; setTextColor(0xFFAAAAAA.toInt()); maxLines = 1 }
        playBtn = button("▶  Play") { togglePlay() }.apply { textSize = 20f }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(nowPlaying)
                addView(status)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(playBtn, LinearLayout.LayoutParams(dp(140), dp(64)))
        })
        return root
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Același stil de butoane ca în BT Touchpad: colțuri rotunjite, contur subțire, ușor relief. */
    private fun shape(top: Long, bottom: Long, stroke: Long) = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top.toInt(), bottom.toInt())
    ).apply {
        cornerRadius = dp(10).toFloat()
        setStroke(maxOf(1, dp(1)), stroke.toInt())
    }

    private fun highlight(b: Button, on: Boolean) {
        b.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(0xFF262626, 0xFF3A3A3A, 0xFFA0A0A0))
            addState(
                intArrayOf(),
                if (on) shape(0xFF2F6FB5, 0xFF1F4F85, 0xFF7FB8FF)      // postul care cântă: albastru
                else shape(0xFF545454, 0xFF333333, 0xFF808080)
            )
        }
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(0xFFFFFFFF.toInt())
        gravity = Gravity.CENTER
        highlight(this, false)
        setOnClickListener { onClick() }
    }
}
