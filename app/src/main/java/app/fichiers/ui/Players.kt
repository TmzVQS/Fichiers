package app.fichiers.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import app.fichiers.Opener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Lecteur de musique et de vidéos : les autres fichiers du même genre dans le dossier suivent
 * (précédent / suivant). Mis en pause quand on quitte l'écran ou qu'on éteint le téléphone.
 */
@OptIn(UnstableApi::class)
@Composable
fun MediaPlayerScreen(vm: MainViewModel, paths: List<String>, start: Int) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    var index by remember { mutableIntStateOf(start.coerceIn(0, (paths.size - 1).coerceAtLeast(0))) }
    val player = remember {
        // Met en pause la musique d'une autre appli, et se met en pause si les écouteurs sont débranchés
        ExoPlayer.Builder(context).setHandleAudioBecomingNoisy(true).setAudioAttributes(androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA).setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).build().apply {
            setMediaItems(paths.map { p ->
                MediaItem.Builder().setUri(Uri.fromFile(File(p))).setMediaId(p)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(File(p).nameWithoutExtension).build()).build()
            }, index, 0L)
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(Unit) {
        Immersive.on = true
        val l = object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) { index = player.currentMediaItemIndex }
        }
        player.addListener(l)
        // Téléphone éteint, ou autre appli : on met en pause plutôt que de jouer sans le savoir
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.lifecycle.addObserver(obs)
        onDispose { lifecycle.lifecycle.removeObserver(obs); player.removeListener(l); player.release(); Immersive.on = false }
    }
    val current = File(paths.getOrElse(index) { paths.first() })
    val isAudio = remember(paths) { app.fichiers.data.Kinds.kindOf(File(paths.first()).name) == app.fichiers.data.Kind.AUDIO }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({
            PlayerView(it).apply {
                this.player = player
                // Vidéo : l'écran ne s'éteint pas pendant la lecture
                if (!isAudio) player.addListener(object : Player.Listener { override fun onIsPlayingChanged(playing: Boolean) { keepScreenOn = playing } })
                setShowNextButton(paths.size > 1); setShowPreviousButton(paths.size > 1)
                // Musique : pochette du fichier et commandes toujours visibles ; vidéo : commandes qui s'effacent
                artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_FIT
                controllerAutoShow = true
                if (isAudio) { controllerShowTimeoutMs = 0; controllerHideOnTouch = false; showController() } else controllerShowTimeoutMs = 3500
            }
        }, Modifier.fillMaxSize().navigationBarsPadding())
        Row(Modifier.fillMaxWidth().background(Color(0x99000000)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(current.name, color = Color.White, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                if (paths.size > 1) Text("${index + 1} / ${paths.size}", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            }
            IconButton(onClick = { Opener.share(context, listOf(current)) }) { Icon(Icons.Rounded.Share, "Partager", tint = Color.White) }
            IconButton(onClick = { player.pause(); Opener.view(context, current, choose = true) }) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Ouvrir avec", tint = Color.White)
            }
        }
    }
}

/** Lecteur de PDF : les pages les unes sous les autres, pincer pour zoomer, double-toucher. */
@Composable
fun PdfScreen(vm: MainViewModel, path: String) {
    val context = LocalContext.current
    val file = File(path)
    // PdfRenderer ne sert qu'une page à la fois : un seul accès à la fois
    val lock = remember { Mutex() }
    val doc by produceState<Result<PdfRenderer>?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching { PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)) }
        }
    }
    val app = context.applicationContext as app.fichiers.FichiersApp
    // Fermé une fois la page en cours dessinée (fermer au milieu échouait, et gardait le document en mémoire)
    DisposableEffect(path) { onDispose { doc?.getOrNull()?.let { r -> app.scope.launch { lock.withLock { runCatching { r.close() } } } } } }
    val list = rememberLazyListState()
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(Color(0xFF3A3A3A))) {
        val d = doc
        when {
            d == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            d.isFailure -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val locked = d.exceptionOrNull() is SecurityException
                Icon(if (locked) Icons.Rounded.Lock else Icons.Rounded.PictureAsPdf, null, tint = Color.White)
                Text(if (locked) "Ce PDF est protégé par un mot de passe." else "Ce PDF ne peut pas être affiché.", color = Color.White,
                    modifier = Modifier.padding(top = 12.dp))
                TextButton(onClick = { Opener.view(context, file, choose = true) }) { Text("Ouvrir avec une autre appli") }
            }
            else -> {
                val r = d.getOrThrow()
                LazyColumn(state = list, contentPadding = PaddingValues(top = 72.dp, bottom = 24.dp, start = 8.dp, end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                        // Largeur connue dès la mise en page (pointerInput ne démarre qu'au premier toucher)
                        .onSizeChanged { width = it.width }
                        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2f; offsetX = 0f }) }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val e = awaitPointerEvent()
                                    // Deux doigts : zoom ; un doigt sur une page agrandie : déplacement de côté
                                    if (e.changes.size >= 2 && e.calculateCentroid().isSpecified) {
                                        scale = (scale * e.calculateZoom()).coerceIn(1f, 4f)
                                        e.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                    if (scale > 1f) {
                                        val max = size.width * (scale - 1f) / 2f
                                        offsetX = (offsetX + e.calculatePan().x).coerceIn(-max, max)
                                    } else offsetX = 0f
                                } while (e.changes.any { it.pressed })
                            }
                        }
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offsetX; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f) },
                ) {
                    items(r.pageCount) { i -> PdfPage(r, i, lock, width) }
                }
                val page by remember { derivedStateOf { list.firstVisibleItemIndex + 1 } }
                Text("$page / ${r.pageCount}", color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp)
                        .background(Color(0x99000000), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 4.dp))
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xCC000000)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
            Text(file.name, color = Color.White, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = { Opener.share(context, listOf(file)) }) { Icon(Icons.Rounded.Share, "Partager", tint = Color.White) }
            IconButton(onClick = { Opener.view(context, file, choose = true) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Ouvrir avec", tint = Color.White) }
        }
    }
}

/** Une page, dessinée à 1,5 × la largeur de l'écran (nette quand on zoome, sans trop de mémoire). */
@Composable
private fun PdfPage(r: PdfRenderer, i: Int, lock: Mutex, width: Int) {
    val ratio by produceState(1f / 1.414f, i) {
        value = withContext(Dispatchers.IO) { lock.withLock { runCatching { r.openPage(i).use { it.width.toFloat() / it.height } }.getOrDefault(1f / 1.414f) } }
    }
    val bmp by produceState<Bitmap?>(null, i, width) {
        if (width <= 0) return@produceState
        value = withContext(Dispatchers.IO) {
            lock.withLock {
                runCatching {
                    r.openPage(i).use { p ->
                        val w = (width * 3 / 2).coerceAtMost(1800)
                        val h = (w * p.height.toFloat() / p.width).toInt().coerceAtLeast(1)
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                            b.eraseColor(android.graphics.Color.WHITE)
                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }.getOrNull()
            }
        }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Color.White)) {
        bmp?.let { Image(it.asImageBitmap(), "Page ${i + 1}", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxSize()) }
            ?: CircularProgressIndicator(Modifier.align(Alignment.Center))
    }
}
