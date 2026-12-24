package app.fichiers

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.fichiers.data.Entry
import app.fichiers.data.Fs
import app.fichiers.service.Message
import app.fichiers.service.Operations
import app.fichiers.ui.ArchiveScreen
import app.fichiers.ui.CategoryScreen
import app.fichiers.ui.CleanListScreen
import app.fichiers.ui.CleanScreen
import app.fichiers.ui.ConflictDialog
import app.fichiers.ui.ContentSearchScreen
import app.fichiers.ui.DialogHost
import app.fichiers.ui.DialogState
import app.fichiers.ui.FichiersTheme
import app.fichiers.ui.FolderScreen
import app.fichiers.ui.HomeScreen
import app.fichiers.ui.Immersive
import app.fichiers.ui.ImageViewerScreen
import app.fichiers.ui.PdfScreen
import app.fichiers.ui.MediaPlayerScreen
import app.fichiers.ui.MainViewModel
import app.fichiers.ui.PasswordDialog
import app.fichiers.ui.Screen
import app.fichiers.ui.SearchScreen
import app.fichiers.ui.SettingsScreen
import app.fichiers.ui.Tab
import app.fichiers.ui.TextEditorScreen
import app.fichiers.ui.TrashScreen
import app.fichiers.ui.VaultScreen
import app.fichiers.ui.openEntry
import app.fichiers.vault.Vault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
    val isRoot = current == Screen.Home || current == Screen.Clean || current == Screen.Vault

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // Les barres de titre gèrent elles-mêmes la barre d'état ; les écrans sans barre de titre aussi
                Box(Modifier.weight(1f)) {
                    when (current) {
                        Screen.Home -> HomeScreen(vm, open, showDialog)
                        is Screen.Folder -> androidx.compose.runtime.key(current.path) { FolderScreen(vm, current.path, open, showDialog, toVault) }
                        is Screen.CategoryList -> CategoryScreen(vm, current.category, open, showDialog, toVault)
                        Screen.Search -> SearchScreen(vm, open, showDialog, toVault)
                        Screen.Clean -> CleanScreen(vm)
                        is Screen.CleanList -> CleanListScreen(vm, current.kind, open)
                        Screen.Trash -> TrashScreen(vm)
                        Screen.Vault -> VaultScreen(vm)
                        Screen.Settings -> SettingsScreen(vm)
                        Screen.ContentSearch -> ContentSearchScreen(vm)
                        is Screen.TextEditor -> androidx.compose.runtime.key(current) { TextEditorScreen(vm, current.path) }
                        is Screen.ImageViewer -> ImageViewerScreen(vm, current.paths, current.index, showDialog)
                        is Screen.MediaPlayer -> androidx.compose.runtime.key(current) { MediaPlayerScreen(vm, current.paths, current.index) }
                        is Screen.Pdf -> androidx.compose.runtime.key(current) { PdfScreen(vm, current.path) }
                        is Screen.ArchiveView -> ArchiveScreen(vm, current.path)
                    }
                }
                // Coller ici (après « Copier » ou « Déplacer »)
                val c = clip
                if (c != null && onPick == null && current is Screen.Folder && selection.isEmpty()) {
                    val n = c.files.size
                    Surface(tonalElevation = 6.dp, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).let { if (!isRoot) it.navigationBarsPadding() else it },
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ContentPaste, null)
                            Spacer(Modifier.size(12.dp))
                            Text("$n élément${if (n > 1) "s" else ""} ${if (c.cut) "à déplacer" else "à copier"}", Modifier.weight(1f))
                            TextButton(onClick = vm::clearClip) { Text("Annuler") }
                            Button(onClick = { vm.paste(File(current.path)) }) { Text(if (c.cut) "Déplacer ici" else "Coller ici") }
                        }
                    }
                }
                if (onPick != null) PickBanner(onCancelPick)
                if (isRoot && selection.isEmpty() && onPick == null && !Immersive.on) NavigationBar {
                    NavigationBarItem(tab == Tab.BROWSE, { vm.selectTab(Tab.BROWSE) }, { Icon(if (tab == Tab.BROWSE) Icons.Rounded.FolderOpen else Icons.Rounded.Folder, null) }, label = { Text("Parcourir") })
                    NavigationBarItem(tab == Tab.CLEAN, { vm.selectTab(Tab.CLEAN) }, { Icon(Icons.Rounded.CleaningServices, null) }, label = { Text("Nettoyer") })
                    NavigationBarItem(tab == Tab.VAULT, { vm.selectTab(Tab.VAULT) }, { Icon(Icons.Rounded.Shield, null) }, label = { Text("Coffre-fort") })
                }
            }
            // Opération en cours (à part : sa progression ne redessine pas tout l'écran)
            RunningCard(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = if (isRoot) 92.dp else 76.dp).navigationBarsPadding())
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (isRoot) 84.dp else 16.dp).navigationBarsPadding())
            if (vaultBusy) Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0x66000000)), contentAlignment = Alignment.Center) {
                Column(Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Chiffrement…")
                }
            }
        }
    }
    DialogHost(vm, dialog) { dialog = null }
    conflict?.let { ConflictDialog(it) }
    password?.let { PasswordDialog(it) }
    vaultAsk?.let { files ->
        val unlocked = app.vault.state.collectAsState().value is Vault.State.Unlocked
        AlertDialog(
            onDismissRequest = { vaultAsk = null },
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

@Composable
private fun RunningCard(modifier: Modifier) {
    val running by Operations.running.collectAsState()
    running?.let { r ->
                Surface(modifier,
                    shape = RoundedCornerShape(18.dp), tonalElevation = 8.dp, shadowElevation = 6.dp) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.op.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val p = r.progress
                                Text(when {
                                    p == null -> "Préparation…"
                                    p.measurable -> p.label + (if (r.queued > 0) " · ${r.queued} en attente" else "")
                                    else -> p.current
                                }, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { Operations.cancel() }) { Icon(Icons.Rounded.Close, "Annuler") }
                        }
                        val p = r.progress
                        if (p == null || !p.measurable) LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 12.dp))
                        else LinearProgressIndicator({ p.fraction }, Modifier.fillMaxWidth().padding(end = 12.dp))
                    }
                }
    }
}

@Composable
private fun PickBanner(onCancel: (() -> Unit)?) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Choisis un fichier (appui long pour en choisir plusieurs)", Modifier.weight(1f), fontSize = 14.sp)
            IconButton(onClick = { onCancel?.invoke() }) { Icon(Icons.Rounded.Close, "Annuler") }
        }
    }
}

/** Premier lancement : Android doit accorder « Accès à tous les fichiers ». */
@Composable
private fun AccessScreen() {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = c.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(88.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.FolderOpen, null, tint = c.onPrimaryContainer, modifier = Modifier.size(44.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text("Bienvenue dans Fichiers", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface)
            Spacer(Modifier.height(12.dp))
            Text("Pour afficher et ranger tes fichiers, Android demande d'autoriser « Accès à tous les fichiers ».\n\n" +
                "Rien ne quitte ton téléphone : Fichiers n'envoie aucune donnée, il se connecte seulement pour ses propres mises à jour.",
                fontSize = 15.sp, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Button(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))) }
                    .onFailure { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }) { Text("Autoriser") }
        }
    }
}
