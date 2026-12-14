package ro.radio.auto

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Redă posturile și le arată în Android Auto (și în notificare / pe ecranul blocat).
 * Merge în fundal; dacă pică internetul, se reconectează singur cât timp vrei să asculți.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("radio", MODE_PRIVATE) }

    // ---------- reconectare ----------
    private var retryDelayMs = 2000L
    private val retry = Runnable {
        if (player.playWhenReady) {
            player.prepare()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("RadioAuto/1.1")
            .setAllowCrossProtocolRedirects(true)     // unele posturi trec de la http la https
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(http))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true                                    // se oprește la apeluri / navigație
            )
            .setHandleAudioBecomingNoisy(true)          // pauză când scoți căștile
            .setWakeMode(C.WAKE_MODE_NETWORK)           // nu doarme cu ecranul stins
            .build()
        player.repeatMode = Player.REPEAT_MODE_ALL      // după ultimul post vine primul
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // fără semnal pe drum: încercăm din nou, din ce în ce mai rar (până la 30 s)
                main.removeCallbacks(retry)
                main.postDelayed(retry, retryDelayMs)
                retryDelayMs = (retryDelayMs * 2).coerceAtMost(30_000L)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) retryDelayMs = 2000L
            }

            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                item?.mediaId?.let { prefs.edit().putString("ultimul_post", it).apply() }
            }
        })

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(open)
            .build()
        // butoanele „anterior / următor” să aibă mereu locul lor în bara de redare din Android Auto
        session.setSessionExtras(Bundle().apply {
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
        })

        loadLastStation()

        // lista nouă de pe GitHub, dacă s-a schimbat ceva
        Thread {
            if (Stations.refresh(this)) main.post {
                session.notifyChildrenChanged(Stations.ROOT_ID, Stations.get(this).size, null)
            }
        }.start()
    }

    /** Pregătește (fără să pornească) ultimul post ascultat, ca butonul Play să-l pornească direct. */
    private fun loadLastStation() {
        val items = Stations.items(this)
        if (items.isEmpty()) return
        val last = prefs.getString("ultimul_post", null)
        val index = items.indexOfFirst { it.mediaId == last }.coerceAtLeast(0)
        player.setMediaItems(items, index, C.TIME_UNSET)
        player.prepare()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // aplicația închisă din lista de aplicații recente: dacă nu cântă, ne oprim de tot
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(retry)
        session.release()
        player.release()
        super.onDestroy()
    }

    /** Ce vede Android Auto: un dosar „Radio” cu toate posturile. */
    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            // grila de posturi: Android Auto citește stilul din parametrii rădăcinii
            Futures.immediateFuture(
                LibraryResult.ofItem(
                    Stations.rootItem(),
                    LibraryParams.Builder().setExtras(Stations.gridExtras()).build()
                )
            )

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val list = if (parentId == Stations.ROOT_ID) Stations.items(this@PlaybackService) else emptyList()
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(list), params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item = Stations.items(this@PlaybackService).firstOrNull { it.mediaId == mediaId }
            return Futures.immediateFuture(
                if (item != null) LibraryResult.ofItem(item, null)
                else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            )
        }

        /**
         * Android Auto trimite doar id-ul postului ales. Punem în listă toate posturile,
         * începând cu cel ales, ca butoanele „următorul / anteriorul” de pe volan să schimbe postul.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val all = Stations.items(this@PlaybackService)
            val wanted = mediaItems.getOrNull(startIndex.coerceAtLeast(0)) ?: mediaItems.firstOrNull()
            val index = all.indexOfFirst { it.mediaId == wanted?.mediaId }
            return Futures.immediateFuture(
                if (index >= 0) MediaSession.MediaItemsWithStartPosition(all, index, C.TIME_UNSET)
                else MediaSession.MediaItemsWithStartPosition(resolve(mediaItems), 0, C.TIME_UNSET)
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(resolve(mediaItems).toMutableList())

        /** Completează adresa stream-ului pentru elementele care vin doar cu id. */
        private fun resolve(items: List<MediaItem>): List<MediaItem> {
            val all = Stations.items(this@PlaybackService)
            return items.mapNotNull { req -> all.firstOrNull { it.mediaId == req.mediaId } ?: req.takeIf { it.localConfiguration != null } }
        }
    }
}
