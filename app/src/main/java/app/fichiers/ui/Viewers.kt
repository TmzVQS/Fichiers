package app.fichiers.ui

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fichiers.Opener
import app.fichiers.data.ArchiveEntry
import app.fichiers.data.Archives
import app.fichiers.data.Fs
import app.fichiers.data.PasswordNeededException
import app.fichiers.service.Message
import app.fichiers.service.Op
import app.fichiers.service.Operations
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

private const val MAX_EDIT_BYTES = 5L * 1024 * 1024

/** Éditeur de texte simple : lecture, modification, enregistrement sûr (fichier provisoire puis échange). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorScreen(vm: MainViewModel, path: String) {
    val c = MaterialTheme.colorScheme
    val file = File(path)
    val scope = rememberCoroutineScope()
    // Texte en cours gardé par l'appli : tourner le téléphone ou passer en thème sombre ne l'efface pas
    val draft = remember { vm.drafts.getOrPut(path) { MainViewModel.Draft() } }
    var original by draft.original
    var text by draft.text
    var readOnly by draft.readOnly
    var wrap by remember { mutableStateOf(true) }
    var askSave by remember { mutableStateOf(false) }
    var charset by draft.charset
    LaunchedEffect(path) {
        if (original != null) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val bytes = runCatching {
                if (file.length() > MAX_EDIT_BYTES) file.inputStream().use { input ->
                    // Début du fichier seulement (readNBytes n'existe qu'à partir d'Android 13)
                    val buf = ByteArray(200_000); var n = 0
                    while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                    // Coupé à une fin de ligne : jamais au milieu d'une lettre accentuée
                    val end = (n - 1 downTo 0).firstOrNull { buf[it] == '\n'.code.toByte() } ?: n
                    buf.copyOf(end)
                } else file.readBytes()
            }.getOrElse { readOnly = "Lecture impossible : ${it.message}"; ByteArray(0) }
            if (file.length() > MAX_EDIT_BYTES) readOnly = "Fichier trop gros pour être modifié (${Fs.formatSize(file.length())}) : seul le début est affiché."
            if (bytes.take(8000).count { it == 0.toByte() } > 0) readOnly = "Ce fichier n'est pas du texte : affichage en lecture seule."
            // UTF-8 si possible, sinon Latin-1 (vieux fichiers Windows)
            val decoded = try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            } catch (e: CharacterCodingException) {
                if (file.length() <= MAX_EDIT_BYTES) charset = Charsets.ISO_8859_1
                String(bytes, Charsets.ISO_8859_1)
            }
            original = decoded; text = decoded
        }
    }
    val modified = original != null && text != original
    fun save(then: () -> Unit = {}) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                // Vieux fichier (Latin-1) où l'on a ajouté « € », un émoji… : enregistré en UTF-8, sinon ils deviendraient « ? »
                if (!charset.newEncoder().canEncode(text)) charset = Charsets.UTF_8
                val tmp = File(file.parentFile, ".${file.name}.enregistrement")
                runCatching {
                    tmp.writeText(text, charset)
                    if (!tmp.renameTo(file)) { file.writeText(text, charset); tmp.delete() }
                }.onFailure { tmp.delete() }.isSuccess
            }
            if (ok) { original = text; Operations.post(Message("Enregistré")); Operations.scan(vm.getApplication(), listOf(file)); then() }
            else Operations.post(Message("Enregistrement impossible"))
        }
    }
    BackHandler(modified) { askSave = true }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { if (modified) askSave = true else vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            title = {
                Column {
                    Text(file.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    if (modified) Text("Modifié", fontSize = 12.sp, color = c.primary)
                }
            },
            actions = {
                IconButton(onClick = { wrap = !wrap }) { Icon(Icons.AutoMirrored.Rounded.WrapText, if (wrap) "Ne pas couper les lignes" else "Couper les lignes") }
                if (readOnly == null) IconButton(onClick = { save() }, enabled = modified) { Icon(Icons.Rounded.Save, "Enregistrer") }
            },
        )
        readOnly?.let { Text(it, fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.background(c.surfaceContainer).fillMaxWidth().padding(12.dp)) }
        if (original == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            val textStyle = TextStyle(color = c.onSurface, fontSize = 14.sp, fontFamily = FontFamily.Monospace, lineHeight = 20.sp)
            val mod = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).let { if (wrap) it else it.horizontalScroll(rememberScrollState()) }
                .padding(horizontal = 14.dp, vertical = 10.dp).navigationBarsPadding()
            BasicTextField(text, { if (readOnly == null) text = it }, mod.let { if (wrap) it.fillMaxWidth() else it.width(4000.dp) },
                readOnly = readOnly != null, textStyle = textStyle, cursorBrush = SolidColor(c.primary))
        }
    }
    if (askSave) AlertDialog(
        onDismissRequest = { askSave = false },
        title = { Text("Enregistrer les modifications ?") },
        confirmButton = { TextButton(onClick = { askSave = false; save { vm.back() } }) { Text("Enregistrer") } },
        dismissButton = {
            Row {
                TextButton(onClick = { askSave = false; original = text; vm.back() }) { Text("Ne pas enregistrer", color = c.error) }
                TextButton(onClick = { askSave = false }) { Text("Annuler") }
            }
        },
    )
}

/** Visionneuse de photos : balayer, pincer pour zoomer, double-toucher. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageViewerScreen(vm: MainViewModel, paths: List<String>, start: Int, showDialog: (DialogState) -> Unit) {
    val context = LocalContext.current
    val pager = rememberPagerState(start.coerceIn(0, (paths.size - 1).coerceAtLeast(0))) { paths.size }
    var chrome by remember { mutableStateOf(true) }
    val current = File(paths.getOrElse(pager.currentPage) { paths.first() })
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { paths[it] }) { i -> ZoomableImage(File(paths[i])) { chrome = !chrome } }
        if (chrome) {
            Row(Modifier.fillMaxWidth().background(Color(0x99000000)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(current.name, color = Color.White, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text("${pager.currentPage + 1} / ${paths.size} · ${formatDate(current.lastModified())}", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)).navigationBarsPadding().padding(8.dp)) {
                listOf(
                    Triple(Icons.Rounded.Share, "Partager") { Opener.share(context, listOf(current)) },
                    Triple(Icons.AutoMirrored.Rounded.OpenInNew, "Ouvrir avec") { if (!Opener.view(context, current, choose = true)) Unit },
                    Triple(Icons.Rounded.Info, "Propriétés") { showDialog(DialogState.Properties(listOf(current))) },
                    Triple(Icons.Rounded.Delete, "Supprimer") { showDialog(DialogState.Delete(listOf(current))) },
                ).forEach { (icon, label, action) ->
                    Column(Modifier.weight(1f).clickable(onClick = action).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(icon, label, tint = Color.White)
                        Text(label, color = Color.White, fontSize = 11.sp)
                    }
                }
            }
        }
    }
    // Photo supprimée depuis la visionneuse : on revient à la liste
    val changes by Operations.changes.collectAsState()
    LaunchedEffect(changes) { if (changes > 0 && !current.exists()) vm.back() }
}

@Composable
private fun ZoomableImage(file: File, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    /** Taille de l'image affichée (connue une fois chargée). */
    var img by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Unspecified) }
    val context = LocalContext.current
    /** Déplacement possible : jusqu'aux bords de l'image agrandie, jamais au-delà (sinon on ne voit plus que du noir). */
    fun clamp(o: Offset, sc: Float): Offset {
        if (box.width == 0 || sc <= 1f) return Offset.Zero
        val w = box.width.toFloat(); val h = box.height.toFloat()
        val iw = if (img.isSpecified && img.width > 0f) img.width else w
        val ih = if (img.isSpecified && img.height > 0f) img.height else h
        val fit = minOf(w / iw, h / ih)
        val maxX = maxOf(0f, (iw * fit * sc - w) / 2f)
        val maxY = maxOf(0f, (ih * fit * sc - h) / 2f)
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }
    Box(Modifier.fillMaxSize()
        .onSizeChanged { box = it }
        .pointerInput(file) {
            detectTapGestures(onTap = { onTap() }, onDoubleTap = { tap ->
                if (scale > 1f) { scale = 1f; offset = Offset.Zero }
                else { scale = 2.5f; offset = clamp((Offset(size.width / 2f, size.height / 2f) - tap) * 1.5f, 2.5f) }
            })
        }
        .pointerInput(file) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    val zoom = event.calculateZoom()
                    val pan = event.calculatePan()
                    // Doigts levés : pas de centre ; le prendre donnerait un décalage « NaN » (image plus dessinée du tout)
                    val centroid = event.calculateCentroid()
                    if ((event.changes.size >= 2 || scale > 1f) && centroid.isSpecified) {
                        val c = centroid - Offset(size.width / 2f, size.height / 2f)
                        val newScale = (scale * zoom).coerceIn(1f, 6f)
                        // Le point sous les doigts reste en place pendant le zoom
                        val next = if (newScale == 1f) Offset.Zero else clamp((offset + c) * (newScale / scale) - c + pan, newScale)
                        // Un doigt, au bord de l'image agrandie, vers l'extérieur : on laisse passer à l'image voisine
                        val atEdge = event.changes.size == 1 && zoom == 1f && kotlin.math.abs(pan.x) > kotlin.math.abs(pan.y) && pan.x != 0f && next.x == offset.x
                        offset = next
                        scale = newScale
                        if (!atEdge) event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(file).size(2560).build(),
            contentDescription = file.name,
            contentScale = ContentScale.Fit,
            onSuccess = { img = it.painter.intrinsicSize },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            },
        )
    }
}

/** Contenu d'une archive : tout extraire, ou seulement certains éléments. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveScreen(vm: MainViewModel, path: String) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val file = File(path)
    var entries by remember { mutableStateOf<List<ArchiveEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf<String?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(path, password) {
        error = null
        withContext(Dispatchers.IO) {
            try {
                val raw = Archives.list(file, password)
                // Certaines archives n'ont pas d'entrée pour leurs dossiers : on les reconstitue pour l'affichage
                val known = raw.filter { it.isDir }.map { it.path.trimEnd('/') }.toHashSet()
                val implied = raw.flatMap { e ->
                    val parts = e.path.trimEnd('/').split('/').dropLast(1)
                    parts.indices.map { i -> parts.take(i + 1).joinToString("/") }
                }.filter { it.isNotEmpty() && it !in known }.distinct().map { ArchiveEntry("$it/", 0, true, 0) }
                entries = (raw + implied).sortedBy { it.path.lowercase() }
            } catch (e: PasswordNeededException) {
                wrong = e.wrong; askPassword = true
            } catch (e: Throwable) {
                error = e.message ?: "Archive illisible"
            }
        }
    }
    val list = entries.orEmpty()
    val total = list.sumOf { it.size.coerceAtLeast(0) }
    val dest = Fs.uniqueTarget(file.parentFile!!, Archives.baseName(file), true)
    fun extract(only: Set<String>?) {
        Operations.start(context, Op.Extract(file, dest, only, password))
        vm.back()
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            title = {
                Column {
                    Text(file.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    if (entries != null) Text("${list.count { !it.isDir }} fichiers · ${Fs.formatSize(total)} une fois extraits", fontSize = 12.sp, color = c.onSurfaceVariant)
                }
            },
        )
        when {
            error != null -> EmptyState(Icons.Rounded.Info, "Impossible d'ouvrir cette archive", error)
            entries == null -> if (!askPassword) LinearProgressIndicator(Modifier.fillMaxWidth()) else EmptyState(Icons.Rounded.Lock, "Archive protégée par mot de passe")
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(list, key = { it.path }) { e ->
                    val depth = e.path.trimEnd('/').count { it == '/' }
                    Row(Modifier.fillMaxWidth().clickable { checked = if (e.path in checked) checked - e.path else checked + e.path }
                        .padding(start = (16 + depth * 16).dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        KindBadge(if (e.isDir) app.fichiers.data.Kind.FOLDER else app.fichiers.data.Kinds.kindOf(e.path), 34.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.path.trimEnd('/').substringAfterLast('/'), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            if (!e.isDir && e.size >= 0) Text(Fs.formatSize(e.size), fontSize = 12.sp, color = c.onSurfaceVariant)
                        }
                        Checkbox(e.path in checked, { on -> checked = if (on) checked + e.path else checked - e.path })
                    }
                }
            }
        }
        if (entries != null) Surface(tonalElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Text("Vers « ${dest.name} », à côté de l'archive", fontSize = 13.sp, color = c.onSurfaceVariant)
                Row(Modifier.padding(top = 8.dp)) {
                    if (checked.isNotEmpty()) OutlinedButton(onClick = { extract(checked) }, Modifier.weight(1f)) { Text("Extraire (${checked.size})") }
                    if (checked.isNotEmpty()) Spacer(Modifier.width(10.dp))
                    Button(onClick = { extract(null) }, Modifier.weight(1f)) { Text("Tout extraire") }
                }
            }
        }
    }
    if (askPassword) {
        var pwd by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { askPassword = false; vm.back() },
            title = { Text(if (wrong) "Mot de passe incorrect" else "Archive protégée") },
            text = { OutlinedTextField(pwd, { pwd = it }, singleLine = true, label = { Text("Mot de passe") }, visualTransformation = PasswordVisualTransformation()) },
            confirmButton = { TextButton(onClick = { askPassword = false; password = pwd }, enabled = pwd.isNotEmpty()) { Text("Ouvrir") } },
            dismissButton = { TextButton(onClick = { askPassword = false; vm.back() }) { Text("Annuler") } },
        )
    }
}
