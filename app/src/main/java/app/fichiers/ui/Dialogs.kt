package app.fichiers.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.fichiers.data.ConflictChoice
import app.fichiers.data.Duplicates
import app.fichiers.data.Fs
import app.fichiers.data.Kinds
import app.fichiers.data.RenameRule
import app.fichiers.data.BatchRename
import app.fichiers.data.Sort
import app.fichiers.data.SortBy
import app.fichiers.service.ConflictPrompt
import app.fichiers.service.PasswordPrompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Saisie d'un nom ; [selectBase] : seul le nom est présélectionné, pas l'extension. */
@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    isDir: Boolean,
    validate: (String) -> String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val base = Fs.splitName(initial, isDir).first.length
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, base))) }
    val error = validate(value.text.trim()).takeIf { value.text.isNotEmpty() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(value, { value = it }, singleLine = true, isError = error != null,
                supportingText = { if (error != null) Text(error) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (validate(value.text.trim()) == null) onConfirm(value.text.trim()) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus))
        },
        confirmButton = { TextButton(onClick = { onConfirm(value.text.trim()) }, enabled = validate(value.text.trim()) == null) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Confirmation de suppression (corbeille ou définitive). */
@Composable
fun DeleteDialog(count: Int, names: String, toTrash: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (toTrash) "Mettre à la corbeille ?" else "Supprimer définitivement ?") },
        text = {
            Text(if (toTrash) "$names ira dans la corbeille, où tu pourras le récupérer pendant 30 jours."
            else "$names sera supprimé" + (if (count > 1) "s" else "") + " pour de bon. Ce n'est pas réversible.")
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(if (toTrash) "Mettre à la corbeille" else "Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Un élément du même nom existe déjà : que faire ? */
@Composable
fun ConflictDialog(prompt: ConflictPrompt) {
    val c = prompt.conflict
    var forAll by remember(prompt) { mutableStateOf(false) }
    fun answer(choice: ConflictChoice) = prompt.answer.complete(choice to forAll)
    AlertDialog(
        onDismissRequest = { prompt.answer.complete(null) },
        title = { Text(if (c.bothFolders) "Ce dossier existe déjà" else "Ce fichier existe déjà") },
        text = {
            Column {
                Text("« ${c.target.name} » existe déjà dans « ${c.target.parentFile?.name} ».")
                if (!c.bothFolders && c.target.isFile) {
                    Spacer(Modifier.size(8.dp))
                    Text("Existant : ${Fs.formatSize(c.target.length())}, ${formatDate(c.target.lastModified())}\n" +
                        "Nouveau : ${Fs.formatSize(c.source.length())}, ${formatDate(c.source.lastModified())}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp).clickable { forAll = !forAll }) {
                    Checkbox(forAll, { forAll = it })
                    Text("Faire de même pour les suivants")
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                    if (c.bothFolders) TextButton(onClick = { answer(ConflictChoice.MERGE) }) { Text("Fusionner les dossiers") }
                    else TextButton(onClick = { answer(ConflictChoice.REPLACE) }) { Text("Remplacer") }
                    TextButton(onClick = { answer(ConflictChoice.KEEP_BOTH) }) { Text("Garder les deux") }
                    TextButton(onClick = { answer(ConflictChoice.SKIP) }) { Text("Ignorer") }
                    TextButton(onClick = { prompt.answer.complete(null) }) { Text("Tout annuler", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
fun PasswordDialog(prompt: PasswordPrompt) {
    var pwd by remember(prompt) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(prompt) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = { prompt.answer.complete(null) },
        title = { Text(if (prompt.wrong) "Mot de passe incorrect" else "Archive protégée") },
        text = {
            Column {
                Text("Mot de passe de « ${prompt.archive.name} » :")
                OutlinedTextField(pwd, { pwd = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (pwd.isNotEmpty()) prompt.answer.complete(pwd) }),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(focus))
            }
        },
        confirmButton = { TextButton(onClick = { prompt.answer.complete(pwd) }, enabled = pwd.isNotEmpty()) { Text("Extraire") } },
        dismissButton = { TextButton(onClick = { prompt.answer.complete(null) }) { Text("Annuler") } },
    )
}

/** Propriétés : emplacement, taille (calculée pour un dossier), dates, empreinte SHA-256 à la demande. */
@Composable
fun PropertiesDialog(files: List<File>, onDismiss: () -> Unit) {
    val single = files.singleOrNull()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val stats by produceState<Triple<Long, Int, Int>?>(null, files) {
        value = withContext(Dispatchers.IO) {
            var size = 0L; var nf = 0; var nd = 0
            files.forEach { f -> size += Fs.size(f); val (a, b) = Fs.count(f); nf += a; nd += b }
            Triple(size, nf, nd)
        }
    }
    var hash by remember { mutableStateOf<String?>(null) }
    var hashing by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(single?.name ?: "${files.size} éléments", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                @Composable fun line(k: String, v: String, copy: Boolean = false) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).let { if (copy) it.clickable { clipboard.setText(AnnotatedString(v)) } else it }) {
                        Text(k, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        Text(v, fontSize = 15.sp, fontFamily = if (copy && k == "SHA-256") FontFamily.Monospace else null)
                    }
                }
                if (single != null) {
                    line("Type", if (single.isDirectory) "Dossier" else Kinds.kindOf(single.name).label + Kinds.extension(single.name).let { if (it.isEmpty()) "" else " (.$it)" })
                    line("Emplacement", single.parent ?: "/", copy = true)
                }
                val s = stats
                line("Taille", if (s == null) "Calcul…" else Fs.formatSize(s.first) + "  (${"%,d".format(s.first).replace(',', ' ')} octets)")
                if (s != null && (files.size > 1 || single?.isDirectory == true)) line("Contenu", "${s.second} fichier${if (s.second > 1) "s" else ""}, ${s.third} dossier${if (s.third > 1) "s" else ""}")
                if (single != null) {
                    line("Modifié", formatDate(single.lastModified()))
                    if (single.isFile) {
                        line("Fichier caché", if (Fs.isHidden(single)) "Oui" else "Non")
                        val h = hash
                        if (h != null) line("SHA-256", h, copy = true)
                        else TextButton(onClick = {
                            hashing = true
                            scope.launch { hash = withContext(Dispatchers.IO) { runCatching { Duplicates.fullHash(single) }.getOrDefault("Illisible") }; hashing = false }
                        }, enabled = !hashing) { Text(if (hashing) "Calcul de l'empreinte…" else "Calculer l'empreinte SHA-256") }
                    }
                }
                if (single != null) Text("Touche l'emplacement pour le copier.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

@Composable
fun SortDialog(sort: Sort, onDismiss: () -> Unit, onChange: (Sort) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Trier par") },
        text = {
            Column {
                SortBy.entries.forEach { by ->
                    Row(Modifier.fillMaxWidth().clickable { onChange(sort.copy(by = by)) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(sort.by == by, { onChange(sort.copy(by = by)) })
                        Text(by.label)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!sort.descending, { onChange(sort.copy(descending = false)) }, { Text(if (sort.by == SortBy.NAME) "A → Z" else if (sort.by == SortBy.DATE) "Ancien d'abord" else "Croissant") })
                    FilterChip(sort.descending, { onChange(sort.copy(descending = true)) }, { Text(if (sort.by == SortBy.NAME) "Z → A" else if (sort.by == SortBy.DATE) "Récent d'abord" else "Décroissant") })
                }
                Row(Modifier.fillMaxWidth().clickable { onChange(sort.copy(foldersFirst = !sort.foldersFirst)) }.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Dossiers en premier", Modifier.weight(1f))
                    Switch(sort.foldersFirst, { onChange(sort.copy(foldersFirst = it)) })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

/** Avant d'installer une APK : nom, version, et version déjà installée. */
@Composable
fun ApkDialog(apk: File, onDismiss: () -> Unit, onInstall: () -> Unit) {
    val context = LocalContext.current
    var loading by remember(apk) { mutableStateOf(true) }
    val info by produceState<Triple<String, String, String?>?>(null, apk) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val p = runCatching { pm.getPackageArchiveInfo(apk.path, 0) }.getOrNull() ?: return@withContext null
            val ai = p.applicationInfo?.apply { sourceDir = apk.path; publicSourceDir = apk.path }
            val label = ai?.loadLabel(pm)?.toString() ?: p.packageName
            val installed = runCatching { pm.getPackageInfo(p.packageName, 0).versionName }.getOrNull()
            Triple(label, p.versionName ?: "?", installed)
        }
        loading = false
    }
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, apk) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                pm.getPackageArchiveInfo(apk.path, 0)?.applicationInfo?.apply { sourceDir = apk.path; publicSourceDir = apk.path }
                    ?.loadIcon(pm)?.toBitmap(128, 128)?.asImageBitmap()
            }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { icon?.let { Image(it, null, Modifier.size(56.dp)) } },
        title = { Text(info?.first ?: apk.name) },
        text = {
            val i = info
            Text(when {
                i == null && loading -> "Lecture…"
                i == null -> "Ce fichier n'est pas une application valide, ou il est endommagé."
                i.third == null -> "Version ${i.second}. Elle n'est pas installée."
                else -> "Version ${i.second}. Installée : ${i.third}."
            } + "\n\nInstalle seulement des applications dont tu connais la source.")
        },
        confirmButton = { TextButton(onClick = onInstall, enabled = info != null) { Text(if (info?.third != null) "Mettre à jour" else "Installer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Renommer plusieurs fichiers : numéroter, remplacer un texte, ajouter avant/après, majuscules. */
@Composable
fun BatchRenameDialog(files: List<File>, onDismiss: () -> Unit, onConfirm: (RenameRule) -> Unit) {
    var mode by remember { mutableStateOf(0) }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val rule: RenameRule = when (mode) {
        0 -> RenameRule.Numbered(a.ifBlank { "Fichier" }, start = 1, digits = if (files.size >= 100) 3 else 2)
        1 -> RenameRule.Replace(a, b)
        2 -> RenameRule.Affix(a, b)
        else -> RenameRule.Case(upper = b != "min")
    }
    // Calculé à part : taper reste fluide même avec des milliers de fichiers
    val computed by produceState<Pair<RenameRule, List<Triple<File, String, String?>>>?>(null, rule, files) {
        value = withContext(Dispatchers.IO) { rule to BatchRename.preview(files, rule) }
    }
    val preview = computed?.second.orEmpty()
    val focus = remember { FocusRequester() }
    LaunchedEffect(mode) { if (mode < 3) runCatching { focus.requestFocus() } }
    val problem = preview.firstOrNull { it.third != null }?.third
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renommer ${files.size} éléments") },
        text = {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Numéroter", "Remplacer", "Ajouter", "Casse").forEachIndexed { i, l ->
                        FilterChip(mode == i, { mode = i; a = ""; b = "" }, { Text(l, fontSize = 12.sp) })
                    }
                }
                when (mode) {
                    0 -> OutlinedTextField(a, { a = it }, label = { Text("Nom de base") }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focus))
                    1 -> {
                        OutlinedTextField(a, { a = it }, label = { Text("Rechercher") }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focus))
                        OutlinedTextField(b, { b = it }, label = { Text("Remplacer par") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    2 -> {
                        OutlinedTextField(a, { a = it }, label = { Text("Avant le nom") }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focus))
                        OutlinedTextField(b, { b = it }, label = { Text("Après le nom") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(b != "min", { b = "" }, { Text("MAJUSCULES") })
                        FilterChip(b == "min", { b = "min" }, { Text("minuscules") })
                    }
                }
                Text("Aperçu", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                LazyColumn(Modifier.heightIn(max = 180.dp)) {
                    items(preview.take(50)) { (f, n, p) ->
                        Text("${f.name}  →  $n", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                            color = if (p != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                }
                if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(rule) }, enabled = computed?.first == rule && problem == null && preview.any { it.first.name != it.second }) { Text("Renommer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Aucune appli pour ce type de fichier. */
@Composable
fun NoAppDialog(file: File, onDismiss: () -> Unit, onText: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aucune appli pour l'ouvrir") },
        text = { Text("Aucune appli installée ne sait ouvrir « ${file.name} ». Tu peux l'afficher comme du texte, ou installer une appli adaptée.") },
        confirmButton = { TextButton(onClick = onText) { Text("Ouvrir comme texte") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
