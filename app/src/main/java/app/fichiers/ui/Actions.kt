package app.fichiers.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import app.fichiers.Opener
import app.fichiers.data.Archives
import app.fichiers.data.BatchRename
import app.fichiers.data.Entry
import app.fichiers.data.Fs
import app.fichiers.data.Kind
import app.fichiers.data.Kinds
import app.fichiers.service.Message
import app.fichiers.service.Op
import app.fichiers.service.Operations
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

/** Écran où l'on peut choisir des fichiers : pendant une sélection, les actions courantes sont en bas. */
@Composable
fun Selectable(vm: MainViewModel, entries: List<Entry>, showDialog: (DialogState) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    val selection by vm.selection.collectAsState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize(), content = content)
        // Choix de fichiers pour une autre appli : seulement « Choisir », en haut
        if (selection.isEmpty() || vm.pickMode != null) return@Box
        val files = remember(selection) { selection.map { File(it) } }
        val noFolder = noFolder(entries, selection)
        ActionBar(listOfNotNull(
            if (noFolder) MenuItem("Partager", Icons.Rounded.Share) { Opener.share(context, files) } else null,
            MenuItem("Copier", Icons.Rounded.ContentCopy) { vm.copy(cut = false); Operations.post(Message("Va dans le dossier voulu, puis « Coller ici »")) },
            MenuItem("Déplacer", Icons.AutoMirrored.Rounded.DriveFileMove) { vm.copy(cut = true); Operations.post(Message("Va dans le dossier voulu, puis « Déplacer ici »")) },
            MenuItem("Supprimer", Icons.Rounded.Delete, danger = true) { showDialog(DialogState.Delete(files)) },
        ), Modifier.align(Alignment.BottomCenter))
    }
}

/** Aucun dossier choisi ? Connu de la liste affichée : pas une lecture du disque par fichier à chaque affichage. */
@Composable
private fun noFolder(entries: List<Entry>, selection: Set<String>): Boolean {
    val folders = remember(entries) { entries.filter { it.isDir }.mapTo(HashSet()) { it.path } }
    return remember(selection, folders) { selection.none { it in folders } }
}

/**
 * Barre du haut pendant une sélection : nombre d'éléments, et dans « ••• » ce qui n'est pas dans la barre du bas.
 * [entries] : les éléments affichés (pour « Tout sélectionner »).
 */
@Composable
fun SelectionBar(vm: MainViewModel, entries: List<Entry>, showDialog: (DialogState) -> Unit, onVault: (List<File>) -> Unit) {
    val context = LocalContext.current
    val selection by vm.selection.collectAsState()
    val files = remember(selection) { selection.map { File(it) } }
    val noFolder = noFolder(entries, selection)
    val single = files.singleOrNull()
    val favorites by vm.store.favorites.collectAsState()
    TopAppBar(
        navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Rounded.Close, "Annuler la sélection") } },
        title = { Text("${selection.size} sélectionné${if (selection.size > 1) "s" else ""}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        actions = {
            // Choix de fichiers pour une autre appli : seulement « Choisir »
            if (vm.pickMode != null) TextButton(onClick = { vm.onPicked?.invoke(files.filter { it.isFile }) }, enabled = files.any { it.isFile }) { Text("Choisir") }
            else MoreMenu(listOfNotNull(
                MenuItem("Tout sélectionner", Icons.Rounded.DoneAll) { vm.selectAll(entries.map { it.path }) },
                if (single != null) MenuItem("Renommer", Icons.Rounded.Edit) { showDialog(DialogState.Rename(single)) } else null,
                if (files.size > 1) MenuItem("Renommer en série", Icons.Rounded.Edit) { showDialog(DialogState.BatchRename(files)) } else null,
                if (single != null && single.isFile) MenuItem("Ouvrir avec…", Icons.AutoMirrored.Rounded.OpenInNew) {
                    if (!Opener.view(context, single, choose = true)) showDialog(DialogState.NoApp(single))
                } else null,
                MenuItem("Compresser (zip)", Icons.Rounded.FolderZip) { showDialog(DialogState.Compress(files, files.first().parentFile!!)) },
                if (single != null && Archives.supported(single)) MenuItem("Extraire ici", Icons.Rounded.Unarchive) {
                    vm.clearSelection()
                    Operations.start(context, Op.Extract(single, Fs.uniqueTarget(single.parentFile!!, Archives.baseName(single), true)))
                } else null,
                if (single != null) MenuItem(if (single.path in favorites) "Retirer des favoris" else "Ajouter aux favoris", if (single.path in favorites) Icons.Rounded.Star else Icons.Rounded.StarBorder) {
                    vm.store.toggleFavorite(single.path); vm.clearSelection()
                } else null,
                if (single != null && single.isDirectory) MenuItem("Raccourci sur l'écran d'accueil", Icons.Rounded.AddToHomeScreen) {
                    if (!Opener.pinFolder(context, single)) Toast.makeText(context, "Ton écran d'accueil ne le permet pas", Toast.LENGTH_SHORT).show()
                    vm.clearSelection()
                } else null,
                if (noFolder) MenuItem("Mettre au coffre-fort", Icons.Rounded.Shield) { onVault(files) } else null,
                MenuItem("Propriétés", Icons.Rounded.Info) { showDialog(DialogState.Properties(files)) },
                MenuItem("Supprimer définitivement", Icons.Rounded.DeleteForever, danger = true) { showDialog(DialogState.Delete(files, permanently = true)) },
            ), "Plus")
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
