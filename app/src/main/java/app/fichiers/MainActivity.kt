package app.fichiers

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.fichiers.data.Entry
import app.fichiers.service.Message
import app.fichiers.service.Operations
import app.fichiers.ui.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.input.pointer.PointerEventPass
import app.fichiers.vault.Vault
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {

    private val vm: MainViewModel by viewModels()
    private var hasAccess by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hasAccess = Environment.isExternalStorageManager()
        if (savedInstanceState == null) handle(intent)
        setContent { FichiersTheme { AppRoot(vm, hasAccess) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == Opener.ACTION_OPEN_FOLDER) intent.getStringExtra(Opener.EXTRA_PATH)?.let { vm.openFromShortcut(it) }
    }

    override fun onResume() {
        super.onResume()
        hasAccess = Environment.isExternalStorageManager()
        (application as FichiersApp).updater.onAppVisible()
        if (hasAccess) vm.refreshAll()
    }

    override fun onStart() {
        super.onStart()
        val app = application as FichiersApp
        if (app.store.autoCheckUpdates.value) app.updater.checkIfDue()
        vm.onVisible()
    }

    override fun onStop() {
        vm.onHidden()
        (application as FichiersApp).updater.onAppHidden()
        super.onStop()
    }
}

/** Où l'on est : l'écran et sa profondeur, pour le sens du glissement. */
private data class Place(val depth: Int, val screen: Screen)

/** Interface complète (aussi utilisée, réduite, pour choisir un fichier pour une autre appli). */
@Composable
fun AppRoot(vm: MainViewModel, hasAccess: Boolean, onPick: ((List<File>) -> Unit)? = null, onCancelPick: (() -> Unit)? = null) {
    val context = LocalContext.current
    val app = context.applicationContext as FichiersApp
    if (!hasAccess) { AccessScreen(); return }

    var dialog by remember { mutableStateOf<DialogState?>(null) }
    var vaultAsk by remember { mutableStateOf<List<File>?>(null) }
    var vaultBusy by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val tab by vm.tab.collectAsState()
    val selection by vm.selection.collectAsState()
    val clip by vm.clip.collectAsState()
    val conflict by Operations.conflict.collectAsState()
    val password by Operations.password.collectAsState()
    val lifecycle = LocalLifecycleOwner.current

    // Notifications de progression : demandées une fois, au premier lancement
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (onPick == null && Build.VERSION.SDK_INT >= 33 && !app.store.askedNotifications) {
            app.store.askedNotifications = true
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Messages des opérations (avec « Annuler » quand c'est possible)
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            Operations.messages.collect { m ->
                launch {
                    // Avec « Annuler », Material garderait le message indéfiniment : on le laisse ~10 s
                    val r = snackbar.showSnackbar(m.text, m.undoLabel, withDismissAction = m.undoLabel == null,
                        duration = if (m.undoLabel != null) androidx.compose.material3.SnackbarDuration.Long else androidx.compose.material3.SnackbarDuration.Short)
                    if (r == SnackbarResult.ActionPerformed) m.undo?.invoke()
                }
            }
        }
    }
    BackHandler { if (!vm.back()) { if (onCancelPick != null) onCancelPick() else (context as? android.app.Activity)?.moveTaskToBack(true) } }

    val open: (Entry, List<Entry>) -> Unit = { e, siblings -> openEntry(vm, context, e, siblings, { dialog = it }, onPick) }
    val toVault: (List<File>) -> Unit = { files -> vaultAsk = files }
    val showDialog: (DialogState) -> Unit = { dialog = it }
    val current = vm.current
    val isRoot = isTab(current)
    val stateHolder = rememberSaveableStateHolder()
    val behind = rememberGraphicsLayer()
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Écrans sur fond noir (photos, vidéos, PDF) : heure et batterie toujours en blanc
    val black = current is Screen.ImageViewer || current is Screen.MediaPlayer || current is Screen.Pdf || Immersive.on
    val darkBars = black || MaterialTheme.colorScheme.background == androidx.compose.ui.graphics.Color.Black
    LaunchedEffect(darkBars) {
        val clear = android.graphics.Color.TRANSPARENT
        val bars = androidx.activity.SystemBarStyle.auto(clear, clear) { darkBars }
        (context as? androidx.activity.ComponentActivity)?.enableEdgeToEdge(bars, bars)
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            Row(Modifier.fillMaxSize()) {
                if (wide && onPick == null && !black && current !is Screen.TextEditor) SideTabs(tab, vm::selectTab)
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    // Un écran ouvert arrive de la droite et repart par là
                    val here = Place(vm.stack.size, current)
                    AnimatedContent(here, Modifier.fillMaxSize().then(if (isRoot && !wide) Modifier.glassSource(behind) else Modifier), label = "écran", transitionSpec = {
                        val t = tween<androidx.compose.ui.unit.IntOffset>(320, easing = SoftCurve)
                        when {
                            targetState.depth > initialState.depth -> (slideInHorizontally(t) { it } togetherWith slideOutHorizontally(t) { -it / 4 }).apply { targetContentZIndex = 1f }
                            targetState.depth < initialState.depth -> (slideInHorizontally(t) { -it / 4 } togetherWith slideOutHorizontally(t) { it }).apply { targetContentZIndex = -1f }
                            else -> EnterTransition.None togetherWith ExitTransition.None
                        }.using(null)
                    }) { place ->
                        CompositionLocalProvider(LocalBottomPad provides if (isTab(place.screen) && !wide || onPick != null) nav + 88.dp else nav + 24.dp) {
                            // Écran qui s'en va : il ne répond plus au doigt (sinon deux retours d'un coup)
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).then(if (place == here) Modifier else Modifier.pointerInput(Unit) {
                                awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                            }), contentAlignment = Alignment.TopCenter) {
                                Box(Modifier.widthIn(max = maxWidthOf(place.screen)).fillMaxSize().then(if (isTab(place.screen)) Modifier.statusBarsPadding() else Modifier)) {
                                    when (val screen = place.screen) {
                                        Screen.Home -> stateHolder.SaveableStateProvider("accueil") { HomeScreen(vm, open) }
                                        is Screen.Folder -> FolderScreen(vm, screen.path, open, showDialog, toVault)
                                        is Screen.CategoryList -> CategoryScreen(vm, screen.category, open, showDialog, toVault)
                                        Screen.Search -> SearchScreen(vm, open, showDialog, toVault)
                                        Screen.Clean -> stateHolder.SaveableStateProvider("nettoyer") { CleanScreen(vm) }
                                        is Screen.CleanList -> CleanListScreen(vm, screen.kind, open)
                                        Screen.Trash -> TrashScreen(vm)
                                        Screen.Vault -> VaultScreen(vm)
                                        Screen.Settings -> SettingsScreen(vm)
                                        Screen.ContentSearch -> ContentSearchScreen(vm)
                                        is Screen.TextEditor -> TextEditorScreen(vm, screen.path)
                                        is Screen.ImageViewer -> ImageViewerScreen(vm, screen.paths, screen.index, showDialog)
                                        is Screen.MediaPlayer -> MediaPlayerScreen(vm, screen.paths, screen.index)
                                        is Screen.Pdf -> PdfScreen(vm, screen.path)
                                        is Screen.ArchiveView -> ArchiveScreen(vm, screen.path)
                                    }
                                }
                            }
                        }
                    }
                    val c = clip
                    val pasting = c != null && onPick == null && current is Screen.Folder && selection.isEmpty()
                    val tabs = isRoot && !wide && onPick == null && !Immersive.on && !Immersive.selecting
                    if (tabs) FloatingTabs(tab, behind, Modifier.align(Alignment.BottomCenter).padding(bottom = maxOf(nav, 10.dp)), vm::selectTab)
                    // Coller ici (après « Copier » ou « Déplacer »)
                    if (c != null && pasting) PasteBar(c, Modifier.align(Alignment.BottomCenter), vm::clearClip) { vm.paste(File((current as Screen.Folder).path)) }
                    if (onPick != null) PickBanner(vm.pickMode?.multiple == true, Modifier.align(Alignment.BottomCenter), onCancelPick)
                    // Message, puis opération en cours (à part : sa progression ne redessine pas tout l'écran), au-dessus de la barre du bas
                    val low = tabs || pasting || onPick != null || selection.isNotEmpty() || Immersive.selecting || current is Screen.ImageViewer || current is Screen.CleanList || current is Screen.ArchiveView
                    Column(Modifier.align(Alignment.BottomCenter).imePadding().padding(bottom = nav + if (low) 88.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Messages(snackbar)
                        RunningCard(Modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp))
                    }
                }
            }
            if (vaultBusy) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0x66000000)), contentAlignment = Alignment.Center) {
                Column(Modifier.clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Chiffrement…")
                }
            }
        }
    }
    DialogHost(vm, dialog) { dialog = null }
    conflict?.let { androidx.compose.runtime.key(it) { ConflictDialog(it) } }
    password?.let { androidx.compose.runtime.key(it) { PasswordDialog(it) } }
    vaultAsk?.let { files ->
        val unlocked = app.vault.state.collectAsState().value is Vault.State.Unlocked
        Alert(
            onDismissRequest = { vaultAsk = null }, stacked = true,
            title = { Text("Mettre au coffre-fort ?") },
            text = {
                Text(if (unlocked) "${files.size} fichier(s) seront chiffrés dans le coffre, puis supprimés d'ici. Seul ton code (ou ton empreinte) permettra de les revoir."
                else "Le coffre est verrouillé. Ouvre-le d'abord (onglet Coffre-fort), puis recommence.", textAlign = TextAlign.Start)
            },
            confirmButton = {
                if (unlocked) TextButton(onClick = {
                    vaultAsk = null; vm.clearSelection(); vaultBusy = true
                    // Va au bout même si on quitte l'écran
                    app.scope.launch {
                        // Ce qui part au coffre quitte d'abord la recherche dans le contenu
                        withContext(Dispatchers.IO) { app.content.forget(files) }
                        val n = runCatching { app.vault.addFiles(files) }.getOrDefault(0)
                        vaultBusy = false
                        Operations.scan(app, files)
                        Operations.post(Message("$n fichier${if (n > 1) "s" else ""} mis au coffre-fort" +
                            if (n < files.size) ". ${files.size - n} n'ont pas pu être chiffrés : ils sont toujours à leur place." else ""))
                        Operations.notifyChanged()
                    }
                }) { Text("Mettre au coffre") }
                else TextButton(onClick = { vaultAsk = null; vm.selectTab(Tab.VAULT) }) { Text("Ouvrir le coffre") }
            },
            dismissButton = { TextButton(onClick = { vaultAsk = null }) { Text("Annuler") } },
        )
    }
}

/** Écran de départ d'un onglet. */
private fun isTab(s: Screen) = s == Screen.Home || s == Screen.Clean || s == Screen.Vault

/** Grand écran : les réglages et les listes restent lisibles ; photos, vidéos et PDF prennent tout. */
private fun maxWidthOf(s: Screen) = when (s) {
    is Screen.ImageViewer, is Screen.MediaPlayer, is Screen.Pdf -> androidx.compose.ui.unit.Dp.Infinity
    is Screen.Folder, is Screen.CategoryList, Screen.Search, Screen.Vault, is Screen.TextEditor -> 1100.dp
    else -> 720.dp
}

/** Carte posée en bas de l'écran. */
@Composable
private fun BottomCard(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    val dark = isDark()
    val shape = RoundedCornerShape(28.dp)
    Row(modifier.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 10.dp).widthIn(max = 520.dp).fillMaxWidth()
        .shadow(14.dp, shape, ambientColor = androidx.compose.ui.graphics.Color.Black.copy(.35f), spotColor = androidx.compose.ui.graphics.Color.Black.copy(.35f)).clip(shape)
        .background(if (dark) c.surfaceContainerHigh else c.surfaceContainerLowest).pointerInput(Unit) { detectTapGestures { } }
        .heightIn(min = 64.dp).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun PasteBar(c: Clip, modifier: Modifier, onCancel: () -> Unit, onPaste: () -> Unit) = BottomCard(modifier) {
    val n = c.files.size
    IconBadge(Icons.Rounded.ContentPaste, androidx.compose.ui.graphics.Color(0xFF3557D6))
    Spacer(Modifier.width(12.dp))
    Text("$n élément${if (n > 1) "s" else ""} ${if (c.cut) "à déplacer" else "à copier"}", Modifier.weight(1f), fontSize = 15.sp, lineHeight = 19.sp)
    SoftClose("Annuler", onCancel)
    Button(onClick = onPaste) { Text(if (c.cut) "Déplacer ici" else "Coller ici") }
}

@Composable
private fun RunningCard(modifier: Modifier) {
    val running by Operations.running.collectAsState()
    val c = MaterialTheme.colorScheme
    running?.let { r ->
        Column(modifier.fillMaxWidth().shadow(12.dp, RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).background(if (isDark()) c.surfaceContainerHigh else c.surfaceContainerLowest)
            .padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.op.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val p = r.progress
                    Text(when {
                        p == null -> "Préparation…"
                        p.measurable -> p.label + (if (r.queued > 0) " · ${r.queued} en attente" else "")
                        else -> p.current
                    }, fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SoftClose("Annuler") { Operations.cancel() }
            }
            val p = r.progress
            if (p == null || !p.measurable) LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 12.dp))
            else LinearProgressIndicator({ p.fraction }, Modifier.fillMaxWidth().padding(end = 12.dp))
        }
    }
}

@Composable
private fun PickBanner(multiple: Boolean, modifier: Modifier, onCancel: (() -> Unit)?) = BottomCard(modifier) {
    Text(if (multiple) "Choisis un fichier (appui long pour en choisir plusieurs)" else "Choisis un fichier", Modifier.weight(1f), fontSize = 15.sp, lineHeight = 19.sp)
    SoftClose("Annuler") { onCancel?.invoke() }
}

/** Premier lancement : Android doit accorder « Accès à tous les fichiers ». */
@Composable
private fun AccessScreen() {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = c.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(40.dp))
                IconBadge(Icons.Rounded.FolderOpen, androidx.compose.ui.graphics.Color(0xFF3557D6), 88.dp)
                Spacer(Modifier.height(20.dp))
                Text("Bienvenue dans Fichiers", fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                SoftCard {
                    Text("Pour afficher et ranger tes fichiers, Android demande d'autoriser « Accès à tous les fichiers ».\n\n" +
                        "Rien ne quitte ton téléphone : Fichiers n'envoie aucune donnée, il se connecte seulement pour ses propres mises à jour.")
                }
            }
            Button(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))) }
                    .onFailure { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }, Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = 52.dp)) { Text("Autoriser") }
        }
    }
}
