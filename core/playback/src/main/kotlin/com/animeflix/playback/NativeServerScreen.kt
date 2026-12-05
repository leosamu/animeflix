package com.animeflix.playback

import android.util.Log
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.animeflix.data.Mp4UploadResolver
import com.animeflix.data.ResolvedVideo
import com.animeflix.model.PlaybackServer
import com.animeflix.model.playbackTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NativeServerScreen(title: String, episodeUrl: String, servers: List<PlaybackServer>, loading: Boolean,
    serverError: String?, position: Long, watched: Boolean, onProgress: (String, Long, Long) -> Unit,
    onMark: () -> Unit, onBack: () -> Unit, onWeb: () -> Unit, tv: Boolean = false,
    onEnded: (String, Long, Long) -> Unit = { _, _, _ -> }) {
    var selectedUrl by rememberSaveable(episodeUrl) { mutableStateOf<String?>(null) }
    val selected = servers.find { it.embedUrl == selectedUrl } ?: servers.firstOrNull { Mp4UploadResolver.supports(it.embedUrl) }
        ?: servers.firstOrNull { ProviderPolicy.supports(it.embedUrl) }
    var retry by remember { mutableIntStateOf(0) }
    // An old cancelled request must not clear the state of a newly selected provider.
    var video by remember(episodeUrl, selected?.embedUrl, retry) { mutableStateOf<ResolvedVideo?>(null) }
    var resolving by remember(episodeUrl, selected?.embedUrl, retry) { mutableStateOf(false) }
    var error by remember(episodeUrl, selected?.embedUrl, retry) { mutableStateOf<String?>(null) }
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    val activity = LocalContext.current.findPlayerActivity()
    BackHandler(enabled = fullScreen) { fullScreen = false }
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
        onDispose {
            if(activity != null && !activity.isChangingConfigurations) {
                activity.requestedOrientation = previous ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
                WindowCompat.setDecorFitsSystemWindows(activity.window, true)
            }
        }
    }
    LaunchedEffect(activity, fullScreen) {
        activity?.let {
            it.requestedOrientation = if(tv) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else if(fullScreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            WindowCompat.setDecorFitsSystemWindows(it.window, !fullScreen)
            WindowCompat.getInsetsController(it.window, it.window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if(fullScreen) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    LaunchedEffect(episodeUrl, selected?.embedUrl, retry) {
        video = null; error = null
        resolving = false
        if(selected == null) return@LaunchedEffect
        if(!Mp4UploadResolver.supports(selected.embedUrl)) {
            if(ProviderPolicy.supports(selected.embedUrl)) resolving = true
            else error = "Este servidor todavía no es compatible con reproducción nativa. Elige otro servidor."
            return@LaunchedEffect
        }
        resolving = true
        try { video = Mp4UploadResolver().resolve(selected); if(tv) fullScreen = true }
        catch(failure: Exception) {
            if(failure is CancellationException) throw failure
            Log.w("AnimeFlixNative", "No se pudo resolver el vídeo: ${failure.javaClass.simpleName}")
            error = "No se pudo obtener el vídeo de este servidor. Reintenta o elige otro."
        } finally { resolving = false }
    }
    if(tv) {
        TvNativePlayerLayout(title, episodeUrl, servers, selected, loading || resolving, error ?: serverError,
            position, watched, menu = !fullScreen, hasVideo = video != null,
            onMenu = { fullScreen = !it }, onSelect = { selectedUrl = it.embedUrl }, onRetry = { retry++ },
            onMark = onMark, onBack = onBack, onWeb = onWeb,
            preparation = {
                if(resolving && selected != null && ProviderPolicy.supports(selected.embedUrl)) {
                    key(episodeUrl, selected.embedUrl, retry) {
                        ProviderVideoResolver(selected, episodeUrl, tv = true,
                            onResolved = { video = it; resolving = false; fullScreen = true },
                            onFailure = { error = it; resolving = false })
                    }
                }
            }, player = {
                video?.let { source -> key(episodeUrl, source.url, retry) {
                    NativeVideo(source, episodeUrl, position, Modifier.fillMaxSize(), onProgress,
                        onRetry = { retry++; fullScreen = false }, fullScreen = fullScreen,
                        onFullScreen = { fullScreen = it }, tv = true, onEnded = onEnded)
                } }
            })
        return
    }
    Scaffold(topBar = { if(!fullScreen) TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { TextButton(onClick = onBack) { Text("Volver") } }) },
        contentWindowInsets = if(fullScreen) WindowInsets(0,0,0,0) else ScaffoldDefaults.contentWindowInsets) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(if(fullScreen) 0.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(if(fullScreen) 0.dp else 12.dp)) {
            if(!fullScreen) {
            Text("ANIMEFLIX · REPRODUCTOR", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                servers.forEach { server -> FilterChip(selected = selected?.embedUrl == server.embedUrl,
                    onClick = { selectedUrl = server.embedUrl }, label = { Text(server.name) }) }
            }
            if(android.net.Uri.parse(selected?.embedUrl.orEmpty()).host in setOf("player.zilla-networks.com", "byselapuix.com"))
                Text("Servidor en pruebas. Si falla, elige Voe, UPNShare o MP4Upload.", style = MaterialTheme.typography.bodySmall)
            if(loading || resolving) LinearProgressIndicator(Modifier.fillMaxWidth())
            (error ?: serverError)?.let { Text(it); TextButton(onClick = { retry++ }) { Text("Reintentar") } }
            if(!loading && selected == null) Text("Este episodio no ofrece un servidor nativo compatible. Puedes probar el modo web.")
            }
            if(resolving && selected != null && ProviderPolicy.supports(selected.embedUrl)) {
                key(episodeUrl, selected.embedUrl, retry) {
                    ProviderVideoResolver(selected, episodeUrl, onResolved = { video = it; resolving = false },
                        onFailure = { error = it; resolving = false })
                }
            }
            video?.let { source -> key(episodeUrl, source.url, retry) {
                NativeVideo(source, episodeUrl, position, Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(if(fullScreen) 0.dp else 16.dp)), onProgress, onRetry = { retry++ },
                    fullScreen = fullScreen, onFullScreen = { fullScreen = it }, onEnded = onEnded)
            } } ?: Spacer(Modifier.weight(1f))
            if(!fullScreen) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { fullScreen = true }, enabled = video != null, modifier = Modifier.weight(1f)) { Text("Ampliar") }
                FilterChip(selected = watched, onClick = onMark, label = { Text(if(watched) "Visto" else "Marcar visto") }, leadingIcon = { EpisodeActionIcon(watched = watched) })
                TextButton(onClick = onWeb) { Text("Modo web") }
            }
            if(selected != null && com.animeflix.data.DownloadOriginPolicy.provider(selected) != null) DownloadEpisodeButton(episodeUrl, title, selected)
            if(position > 0) Text("Continuar en ${playbackTime(position)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun NativeVideo(source: ResolvedVideo, episodeUrl: String, resumePosition: Long, modifier: Modifier,
    onProgress: (String, Long, Long) -> Unit, onRetry: () -> Unit, fullScreen: Boolean, onFullScreen: (Boolean) -> Unit,
    tv: Boolean = false, offline: Boolean = false, offlineCacheId: Long? = null, offlineStreamKeys: List<androidx.media3.common.StreamKey> = emptyList(),
    onEnded: (String, Long, Long) -> Unit = { _, _, _ -> }) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val skipTimes = remember(context) { com.animeflix.data.AniSkipTimes(context) }
    var mediaDuration by remember(episodeUrl) { mutableLongStateOf(0) }
    var intervals by remember(episodeUrl) { mutableStateOf(emptyList<com.animeflix.data.SkipInterval>()) }
    var activeSkip by remember(episodeUrl) { mutableStateOf<com.animeflix.data.SkipInterval?>(null) }
    val skipFocus = remember { FocusRequester() }
    var skipFocused by remember { mutableStateOf(false) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    val save by rememberUpdatedState(onProgress)
    val completed by rememberUpdatedState(onEnded)
    val changeFullScreen by rememberUpdatedState(onFullScreen)
    var failure by remember { mutableStateOf(false) }
    var rejected by remember { mutableStateOf(false) }
    var rejectedFragment by remember { mutableStateOf(false) }
    var played by remember { mutableStateOf(false) }
    var firstFrame by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    val offlineCache = remember(offlineCacheId) { offlineCacheId?.let { OfflineCacheFiles.acquire(context, it) } }
    val player = remember(source.url, episodeUrl) {
        val http = DefaultHttpDataSource.Factory().setUserAgent(source.userAgent)
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
            .setDefaultRequestProperties(buildMap {
                put("Referer", source.referer)
                source.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
                source.origin?.let { put("Origin", it) }
            })
        // The offline path cannot fall back to HTTP, even if local media is missing or incomplete.
        val factory: androidx.media3.datasource.DataSource.Factory = if(offlineCache != null) {
            androidx.media3.datasource.cache.CacheDataSource.Factory().setCache(offlineCache).setUpstreamDataSourceFactory(null).setCacheWriteDataSinkFactory(null)
        } else if(offline) {
            require(android.net.Uri.parse(source.url).scheme == "file")
            androidx.media3.datasource.FileDataSource.Factory()
        } else http
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(factory)).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            setHandleAudioBecomingNoisy(true)
            setMediaItem(MediaItem.Builder().setUri(source.url).setMimeType(source.mimeType).setStreamKeys(offlineStreamKeys).build())
            if(resumePosition > 0) seekTo(resumePosition)
            prepare(); playWhenReady = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
    }
    fun persist() {
        val duration = player.duration
        val position = player.currentPosition
        if(played && duration in 60_000..86_400_000 && position in 0..(duration + 1_500)) save(episodeUrl, position.coerceAtMost(duration), duration)
    }
    DisposableEffect(player, lifecycle) {
        var resumeOnForeground = true
        var endReported = false
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() { firstFrame = true }
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED) Log.d("AnimeFlixPlayback", "Ended: played=$played position=${player.currentPosition} duration=${player.duration}")
                if (playbackState == Player.STATE_ENDED && played && !endReported &&
                    com.animeflix.data.playbackReachedEnd(player.currentPosition, player.duration)) {
                    endReported = true
                    persist()
                    completed(episodeUrl, player.currentPosition, player.duration)
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if(isPlaying) played = true else persist() }
            override fun onPlayerError(error: PlaybackException) {
                failure = true
                val httpError = generateSequence<Throwable>(error) { it.cause }.take(8)
                    .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()
                rejected = httpError?.responseCode == 403
                val uri = httpError?.dataSpec?.uri
                val stage = when {
                    uri?.host == "player.zilla-networks.com" && uri.path.orEmpty().startsWith("/segs/") -> "fragmento"
                    uri?.host == "player.zilla-networks.com" && uri.path.orEmpty().startsWith("/m3u8/") -> "manifiesto"
                    else -> "recurso"
                }
                rejectedFragment = rejected && stage == "fragmento"
                Log.w("AnimeFlixNative", "Fallo: ${error.errorCodeName}; HTTP=${httpError?.responseCode}; host=${uri?.host}; etapa=$stage; causa=${error.cause?.javaClass?.simpleName}")
            }
        }
        player.addListener(listener)
        val observer = LifecycleEventObserver { _, event ->
            if(event == Lifecycle.Event.ON_PAUSE) { resumeOnForeground = player.playWhenReady; persist(); player.pause() }
            else if(event == Lifecycle.Event.ON_RESUME && resumeOnForeground) player.play()
        }
        lifecycle.addObserver(observer)
        onDispose { persist(); lifecycle.removeObserver(observer); player.removeListener(listener); player.release(); offlineCacheId?.let { OfflineCacheFiles.release(context, it) } }
    }
    LaunchedEffect(player) { while(true) { delay(5_000); persist() } }
    LaunchedEffect(episodeUrl, mediaDuration, offline) {
        intervals = emptyList()
        if(mediaDuration in 60_000..86_400_000) intervals = skipTimes.load(episodeUrl, mediaDuration, offline)
    }
    LaunchedEffect(player, intervals, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(true) {
                val duration = player.duration
                if(duration in 60_000..86_400_000) mediaDuration = duration
                activeSkip = if(!failure && player.playbackState != Player.STATE_ENDED)
                    intervals.firstOrNull { it.active(player.currentPosition, duration) } else null
                delay(500)
            }
        }
    }
    // AndroidView.update does not run merely because native controller focus was lost.
    LaunchedEffect(playerView, tv, fullScreen, lifecycle) {
        if (tv && fullScreen) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val view = playerView
                if (view != null && view.hasWindowFocus() && !view.hasFocus() && !skipFocused) view.requestFocus()
                delay(250)
            }
        }
    }
    LaunchedEffect(activeSkip, fullScreen) {
        if (tv && fullScreen && activeSkip == null && skipFocused) {
            skipFocused = false
            withFrameNanos { }
            playerView?.requestFocus()
        }
    }
    Column(modifier) {
        if(buffering && !failure) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(failure) {
            Text(if(offline) "No se pudo leer el archivo descargado. Vuelve a Descargas para eliminarlo y descargarlo de nuevo."
                else if(rejectedFragment) "El servidor HLS entrega el manifiesto, pero rechaza los fragmentos de vídeo (HTTP 403). Prueba otro servidor o el modo web."
                else if(rejected) "Este servidor ha rechazado la reproducción. Prueba otro servidor o el modo web."
                else "No se pudo reproducir el vídeo. El enlace puede haber caducado o el servidor no responder.")
            TextButton(onClick = onRetry) { Text(if(offline) "Volver a Descargas" else "Obtener enlace nuevo") }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
        AndroidView(factory = { viewContext -> object : PlayerView(viewContext) {
            override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                // Intercept before Media3's child controls consume UP; otherwise the Compose button is unreachable.
                if(tv && event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP && activeSkip != null) {
                    if(event.action == android.view.KeyEvent.ACTION_DOWN) runCatching { skipFocus.requestFocus() }
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            playerView = this
            this.player = player; keepScreenOn = true; useController = true
            setFullscreenButtonClickListener { value -> changeFullScreen(value) }
            if(tv) setOnKeyListener { _, key, event ->
                if(key == android.view.KeyEvent.KEYCODE_MENU) {
                    if(event.action == android.view.KeyEvent.ACTION_UP) changeFullScreen(false)
                    true
                } else false
            }
        } }, update = {
            it.setFullscreenButtonState(fullScreen)
            if(tv) {
                it.useController = fullScreen
                it.isFocusable = fullScreen; it.isFocusableInTouchMode = fullScreen
                if(fullScreen && !it.hasFocus() && !skipFocused) { it.requestFocus(); it.showController() }
                if(!fullScreen) { it.hideController(); it.clearFocus() }
            }
        },
            modifier = Modifier.fillMaxSize().semantics { contentDescription = if(firstFrame) "Vídeo listo" else "Cargando vídeo" },
            onRelease = { it.player = null })
        activeSkip?.let { interval ->
            FilledTonalButton(onClick = {
                player.seekTo(interval.target(player.duration))
                activeSkip = null
                persist()
                if(tv) playerView?.requestFocus()
            }, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 88.dp).focusRequester(skipFocus)
                .onFocusChanged { skipFocused = it.hasFocus }.tvRemoteFocus()) {
                Text(interval.label)
            }
        }
        }
    }
}

private fun Context.findPlayerActivity(): Activity? = when(this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findPlayerActivity()
    else -> null
}
