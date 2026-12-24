package app.fichiers.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.fichiers.Opener
import app.fichiers.data.Archives
import app.fichiers.data.BatchRename
import app.fichiers.data.Entry
import app.fichiers.data.Fs
import app.fichiers.data.Kind
import app.fichiers.data.Kinds
import app.fichiers.service.Op
import app.fichiers.service.Operations
import app.fichiers.service.Message
import java.io.File
import java.io.IOException

/** Fenêtres de dialogue de l'appli (une seule à la fois). */
sealed interface DialogState {
    data class Rename(val file: File) : DialogState
    data class NewFolder(val dir: File) : DialogState
    data class NewFile(val dir: File) : DialogState
    data class Delete(val files: List<File>, val permanently: Boolean = false) : DialogState
    data class Properties(val files: List<File>) : DialogState
    data object Sort : DialogState
    data class Apk(val file: File) : DialogState
    data class BatchRename(val files: List<File>) : DialogState
    data class Compress(val files: List<File>, val dir: File) : DialogState
    data class NoApp(val file: File) : DialogState
}

/** Ouvre un élément selon son type : dossier, archive, APK, texte, image, musique, vidéo, PDF, sinon l'appli par défaut. */
fun openEntry(vm: MainViewModel, context: android.content.Context, e: Entry, siblings: List<Entry>, showDialog: (DialogState) -> Unit, onPick: ((List<File>) -> Unit)?) {
    if (vm.selection.value.isNotEmpty()) { vm.toggleSelect(e.path); return }
    if (e.isDir) { vm.openFolder(e.file); return }
    if (onPick != null) {
        // Sélection multiple permise : un appui long choisit plusieurs fichiers, un appui simple en envoie un
        onPick(listOf(e.file)); return
    }
    when {
        Archives.supported(e.file) -> vm.push(Screen.ArchiveView(e.path))
        e.kind == Kind.APK -> showDialog(DialogState.Apk(e.file))
        Kinds.isText(e.name) -> vm.push(Screen.TextEditor(e.path))
        e.kind == Kind.IMAGE && Kinds.extension(e.name) !in setOf("svg", "dng", "tif", "tiff") -> {
            val images = siblings.filter { it.kind == Kind.IMAGE }
            vm.push(Screen.ImageViewer(images.map { it.path }, images.indexOfFirst { it.path == e.path }.coerceAtLeast(0)))
        }
        // Musique et vidéos : lecteur intégré ; les autres du même genre dans le dossier suivent
        e.kind == Kind.AUDIO || e.kind == Kind.VIDEO -> {
            val same = siblings.filter { it.kind == e.kind }
            vm.push(Screen.MediaPlayer(same.map { it.path }, same.indexOfFirst { it.path == e.path }.coerceAtLeast(0)))
        }
        e.kind == Kind.PDF -> vm.push(Screen.Pdf(e.path))
        else -> if (!Opener.view(context, e.file)) showDialog(DialogState.NoApp(e.file))
    }
}

/**
 * Barre de sélection : nombre d'éléments, partager, copier, couper, supprimer, et le reste dans « ⋮ ».
 * [entries] : les éléments affichés (pour « Tout sélectionner »).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionBar(vm: MainViewModel, entries: List<Entry>, showDialog: (DialogState) -> Unit, onVault: (List<File>) -> Unit) {
    val context = LocalContext.current
    val selection by vm.selection.collectAsState()
    val files = remember(selection) { selection.map { File(it) } }
    // Connu de la liste affichée : pas une lecture du disque par fichier à chaque affichage
    val folders = remember(entries) { entries.filter { it.isDir }.mapTo(HashSet()) { it.path } }
    val noFolder = remember(selection, folders) { selection.none { it in folders } }
    val single = files.singleOrNull()
    val favorites by vm.store.favorites.collectAsState()
    var menu by remember { mutableStateOf(false) }
    // Choix de fichiers pour une autre appli : seulement « Choisir »
    if (vm.pickMode != null) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Rounded.Close, "Annuler la sélection") } },
            title = { Text("${selection.size}") },
            actions = { androidx.compose.material3.TextButton(onClick = { vm.onPicked?.invoke(files.filter { it.isFile }) }, enabled = files.any { it.isFile }) { Text("Choisir") } },
        )
        return
    }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Rounded.Close, "Annuler la sélection") } },
        title = { Text("${selection.size}") },
        actions = {
            if (noFolder) IconButton(onClick = { Opener.share(context, files) }) { Icon(Icons.Rounded.Share, "Partager") }
            IconButton(onClick = { vm.copy(cut = false); Toast.makeText(context, "Va dans le dossier voulu, puis « Coller »", Toast.LENGTH_SHORT).show() }) {
                Icon(Icons.Rounded.ContentCopy, "Copier")
            }
            IconButton(onClick = { vm.copy(cut = true); Toast.makeText(context, "Va dans le dossier voulu, puis « Déplacer ici »", Toast.LENGTH_SHORT).show() }) {
                Icon(Icons.AutoMirrored.Rounded.DriveFileMove, "Déplacer")
            }
            IconButton(onClick = { showDialog(DialogState.Delete(files)) }) { Icon(Icons.Rounded.Delete, "Supprimer") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Plus") }
                DropdownMenu(menu, { menu = false }) {
                    fun item(label: String, action: () -> Unit) = @Composable { DropdownMenuItem({ Text(label) }, { menu = false; action() }) }
                    item("Tout sélectionner") { vm.selectAll(entries.map { it.path }) }()
                    if (single != null) item("Renommer") { showDialog(DialogState.Rename(single)) }()
                    if (files.size > 1) item("Renommer en série") { showDialog(DialogState.BatchRename(files)) }()
                    if (single != null && single.isFile) item("Ouvrir avec…") {
                        if (!Opener.view(context, single, choose = true)) showDialog(DialogState.NoApp(single))
                    }()
                    item("Compresser (zip)") { showDialog(DialogState.Compress(files, files.first().parentFile!!)) }()
                    if (single != null && Archives.supported(single)) item("Extraire ici") {
                        vm.clearSelection()
                        Operations.start(context, Op.Extract(single, Fs.uniqueTarget(single.parentFile!!, Archives.baseName(single), true)))
                    }()
                    if (single != null) item(if (single.path in favorites) "Retirer des favoris" else "Ajouter aux favoris") {
                        vm.store.toggleFavorite(single.path); vm.clearSelection()
                    }()
                    if (single != null && single.isDirectory) item("Raccourci sur l'écran d'accueil") {
                        if (!Opener.pinFolder(context, single)) Toast.makeText(context, "Ton écran d'accueil ne le permet pas", Toast.LENGTH_SHORT).show()
                        vm.clearSelection()
                    }()
                    if (noFolder) item("Mettre au coffre-fort") { onVault(files) }()
                    item("Supprimer définitivement") { showDialog(DialogState.Delete(files, permanently = true)) }()
                    item("Propriétés") { showDialog(DialogState.Properties(files)) }()
                }
            }
        },
    )
}

/** Affiche la fenêtre de dialogue en cours et exécute son action. */
@Composable
fun DialogHost(vm: MainViewModel, dialog: DialogState?, dismiss: () -> Unit) {
    val context = LocalContext.current
    when (val d = dialog) {
        null -> Unit
        is DialogState.Rename -> NameDialog("Renommer", d.file.name, "Renommer", d.file.isDirectory, validate = { n ->
            Fs.nameError(n) ?: if (n != d.file.name && File(d.file.parentFile, n).exists() && !n.equals(d.file.name, ignoreCase = true)) "Ce nom est déjà pris." else null
        }, onDismiss = dismiss) { n ->
            dismiss()
            if (n == d.file.name) return@NameDialog
            // Changement de casse seule (« photo » → « Photo ») : en deux temps
            val target = File(d.file.parentFile, n)
            val ok = if (n.equals(d.file.name, ignoreCase = true)) {
                val tmp = File(d.file.parentFile, ".renommage-${System.nanoTime()}")
                d.file.renameTo(tmp) && (tmp.renameTo(target) || run { tmp.renameTo(d.file); false })
            } else d.file.renameTo(target)
            if (ok) {
                vm.store.replaceFavoritePath(d.file.path, target.path)
                vm.background {
                    vm.content.moved(listOf(d.file to target))
                    Operations.scan(context, listOf(d.file, target))
                }
                if (Kinds.extension(d.file.name) != Kinds.extension(n) && !d.file.isDirectory) Operations.post(Message("Extension modifiée : le fichier pourrait ne plus s'ouvrir correctement."))
            } else Operations.post(Message("Impossible de renommer « ${d.file.name} »"))
            vm.clearSelection(); Operations.notifyChanged()
        }
        is DialogState.NewFolder -> NameDialog("Nouveau dossier", "Nouveau dossier", "Créer", true, validate = { n ->
            Fs.nameError(n) ?: if (File(d.dir, n).exists()) "Ce nom est déjà pris." else null
        }, onDismiss = dismiss) { n ->
            dismiss()
            if (!File(d.dir, n).mkdir()) Operations.post(Message("Impossible de créer le dossier"))
            Operations.notifyChanged()
        }
        is DialogState.NewFile -> NameDialog("Nouveau fichier texte", "Note.txt", "Créer", false, validate = { n ->
            Fs.nameError(n) ?: if (File(d.dir, n).exists()) "Ce nom est déjà pris." else null
        }, onDismiss = dismiss) { n ->
            dismiss()
            val f = File(d.dir, n)
            if (runCatching { f.createNewFile() }.getOrDefault(false)) { Operations.notifyChanged(); vm.push(Screen.TextEditor(f.path)) }
            else Operations.post(Message("Impossible de créer le fichier"))
        }
        is DialogState.Delete -> {
            val useTrash by vm.store.useTrash.collectAsState()
            val toTrash = !d.permanently && useTrash
            DeleteDialog(d.files.size, if (d.files.size == 1) "« ${d.files.first().name} »" else "Ces ${d.files.size} éléments", toTrash, dismiss) {
                dismiss(); vm.delete(d.files, permanently = !toTrash)
            }
        }
        is DialogState.Properties -> PropertiesDialog(d.files) { dismiss() }
        DialogState.Sort -> {
            val sort by vm.store.sort.collectAsState()
            SortDialog(sort, dismiss) { vm.store.setSort(it) }
        }
        is DialogState.Apk -> ApkDialog(d.file, dismiss) {
            dismiss()
            if (!Opener.install(context, d.file)) Operations.post(Message("L'installateur d'Android n'a pas pu s'ouvrir"))
        }
        is DialogState.BatchRename -> BatchRenameDialog(d.files, dismiss) { rule ->
            dismiss(); vm.clearSelection()
            vm.background {
                try {
                    val names = BatchRename.preview(d.files, rule).map { (f, n, _) -> f to File(f.parentFile, n) }
                    val renamed = BatchRename.apply(d.files, rule)
                    vm.content.moved(names)
                    Operations.scan(context, d.files + renamed)
                    Operations.post(Message("${renamed.size} éléments renommés"))
                } catch (e: IOException) {
                    Operations.post(Message(e.message ?: "Renommage impossible"))
                }
                Operations.notifyChanged()
            }
        }
        is DialogState.Compress -> {
            val suggested = (if (d.files.size == 1) Fs.splitName(d.files.first().name, d.files.first().isDirectory).first else "Archive") + ".zip"
            NameDialog("Compresser en zip", Fs.uniqueTarget(d.dir, suggested, false).name, "Compresser", false, validate = { n ->
                Fs.nameError(n) ?: if (!n.lowercase().endsWith(".zip")) "Le nom doit finir par .zip" else if (File(d.dir, n).exists()) "Ce nom est déjà pris." else null
            }, onDismiss = dismiss) { n ->
                dismiss(); vm.clearSelection()
                Operations.start(context, Op.Compress(d.files, File(d.dir, n)))
            }
        }
        is DialogState.NoApp -> NoAppDialog(d.file, dismiss) { dismiss(); vm.push(Screen.TextEditor(d.file.path)) }
    }
}
