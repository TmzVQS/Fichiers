package app.fichiers.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.fichiers.data.BatchRename
import app.fichiers.data.ConflictChoice
import app.fichiers.data.Duplicates
import app.fichiers.data.Fs
import app.fichiers.data.Kinds
import app.fichiers.data.RenameRule
import app.fichiers.data.Sort
import app.fichiers.data.SortBy
import app.fichiers.service.ConflictPrompt
import app.fichiers.service.PasswordPrompt
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Champ prêt à écrire dès que la fenêtre est affichée. */
@Composable
internal fun rememberFocus(key: Any? = Unit, on: Boolean = true): FocusRequester {
    val focus = remember { FocusRequester() }
    LaunchedEffect(key) { if (on) { delay(120); runCatching { focus.requestFocus() } } }
    return focus
}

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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            val focus = rememberFocus()
            OutlinedTextField(value, { value = it }, singleLine = true, isError = error != null,
                supportingText = if (error != null) ({ Text(error) }) else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (validate(value.text.trim()) == null) onConfirm(value.text.trim()) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus))
        },
        confirmButton = { TextButton(onClick = { onConfirm(value.text.trim()) }, enabled = validate(value.text.trim()) == null) { Text(confirm) } },
    )
}

/** Confirmation de suppression (corbeille ou définitive). */
@Composable
fun DeleteDialog(count: Int, names: String, toTrash: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Alert(
        onDismissRequest = onDismiss,
        title = { Text(if (toTrash) "Mettre à la corbeille ?" else "Supprimer définitivement ?") },
        text = {
            Text(if (toTrash) "$names ira dans la corbeille, où tu pourras le récupérer pendant 30 jours."
            else "$names sera supprimé" + (if (count > 1) "s" else "") + " pour de bon. Ce n'est pas réversible.")
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(if (toTrash) "Mettre à la corbeille" else "Supprimer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
        danger = true, stacked = toTrash,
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
        title = { Text(if (c.mixed) "Ce nom est déjà pris" else if (c.bothFolders) "Ce dossier existe déjà" else "Ce fichier existe déjà") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("« ${c.target.name} » existe déjà dans « ${c.target.parentFile?.name} »" + (if (!c.mixed) "." else if (c.target.isDirectory) ", et c'est un dossier." else ", et c'est un fichier."))
                if (!c.bothFolders && c.target.isFile) MenuCard(inset = 16.dp) {
                    InfoLine("Existant", "${Fs.formatSize(c.target.length())}, ${formatDate(c.target.lastModified())}")
                    InfoLine("Nouveau", "${Fs.formatSize(c.source.length())}, ${formatDate(c.source.lastModified())}")
                }
                if (!c.mixed) MenuCard(inset = 16.dp) { SwitchRow("Faire de même pour les suivants", null, forAll) { forAll = it } }
                MenuCard {
                    if (c.bothFolders) MenuRow(Icons.Rounded.CreateNewFolder, Color(0xFF3557D6), "Fusionner les dossiers") { answer(ConflictChoice.MERGE) }
                    else MenuRow(Icons.Rounded.SwapHoriz, Color(0xFFC23A2B), "Remplacer", if (c.mixed && c.target.isDirectory) "Efface le dossier et tout son contenu" else null) { answer(ConflictChoice.REPLACE) }
                    MenuRow(Icons.Rounded.ContentCopy, Color(0xFF3557D6), "Garder les deux") { answer(ConflictChoice.KEEP_BOTH) }
                    MenuRow(Icons.Rounded.SkipNext, Color(0xFF7C7C82), "Ignorer") { answer(ConflictChoice.SKIP) }
                }
                DangerButton("Tout annuler", Icons.Rounded.Close, Modifier.fillMaxWidth()) { prompt.answer.complete(null) }
            }
        },
    )
}

/** Ligne d'information : nom à gauche, valeur à droite. */
@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label); Spacer(Modifier.width(12.dp))
        Text(value, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
fun PasswordDialog(prompt: PasswordPrompt) {
    var pwd by remember(prompt) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { prompt.answer.complete(null) },
        title = { Text(if (prompt.wrong) "Mot de passe incorrect" else "Archive protégée") },
        text = {
            val focus = rememberFocus(prompt)
            Column {
                Text("Mot de passe de « ${prompt.archive.name} » :")
                OutlinedTextField(pwd, { pwd = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (pwd.isNotEmpty()) prompt.answer.complete(pwd) }),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(focus))
            }
        },
        confirmButton = { TextButton(onClick = { prompt.answer.complete(pwd) }, enabled = pwd.isNotEmpty()) { Text("Extraire") } },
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
            Column {
                // Touche une ligne « copy » pour la copier
                @Composable fun line(k: String, v: String, copy: Boolean = false) {
                    Column(Modifier.fillMaxWidth().let { if (copy) it.clickable(onClickLabel = "Copier") { clipboard.setText(AnnotatedString(v)) } else it }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(k, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 17.sp)
                        Text(v, fontSize = if (k == "SHA-256") 14.sp else 17.sp, lineHeight = 22.sp, fontFamily = if (copy && k == "SHA-256") FontFamily.Monospace else null)
                    }
                }
                val s = stats
                MenuCard(inset = 16.dp) {
                    if (single != null) {
                        line("Type", if (single.isDirectory) "Dossier" else Kinds.kindOf(single.name).label + Kinds.extension(single.name).let { if (it.isEmpty()) "" else " (.$it)" })
                        line("Emplacement", single.parent ?: "/", copy = true)
                    }
                    line("Taille", if (s == null) "Calcul…" else Fs.formatSize(s.first) + "  (${"%,d".format(s.first).replace(',', ' ')} octets)")
                    if (s != null && (files.size > 1 || single?.isDirectory == true)) line("Contenu", "${s.second} fichier${if (s.second > 1) "s" else ""}, ${s.third} dossier${if (s.third > 1) "s" else ""}")
                    if (single != null) {
                        line("Modifié", formatDate(single.lastModified()))
                        if (single.isFile) line("Fichier caché", if (Fs.isHidden(single)) "Oui" else "Non")
                        hash?.let { line("SHA-256", it, copy = true) }
                    }
                }
                if (single != null) Footnote("Touche l'emplacement pour le copier.")
                if (single != null && single.isFile && hash == null) OutlinedButton(onClick = {
                    hashing = true
                    scope.launch { hash = withContext(Dispatchers.IO) { runCatching { Duplicates.fullHash(single) }.getOrDefault("Illisible") }; hashing = false }
                }, Modifier.fillMaxWidth().padding(top = 14.dp), enabled = !hashing) { Text(if (hashing) "Calcul de l'empreinte…" else "Calculer l'empreinte SHA-256") }
            }
        },
    )
}

@Composable
fun SortDialog(sort: Sort, onDismiss: () -> Unit, onChange: (Sort) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Trier par") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Choices(SortBy.entries.map { it to it.label }, sort.by) { onChange(sort.copy(by = it)) }
                Segmented(listOf(
                    false to if (sort.by == SortBy.NAME) "A → Z" else if (sort.by == SortBy.DATE) "Ancien d'abord" else "Croissant",
                    true to if (sort.by == SortBy.NAME) "Z → A" else if (sort.by == SortBy.DATE) "Récent d'abord" else "Décroissant",
                ), sort.descending) { onChange(sort.copy(descending = it)) }
                MenuCard(inset = 16.dp) { SwitchRow("Dossiers en premier", null, sort.foldersFirst) { onChange(sort.copy(foldersFirst = it)) } }
            }
        },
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
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon?.let { Image(it, null, Modifier.size(48.dp)); Spacer(Modifier.width(12.dp)) }
                Text(info?.first ?: apk.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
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
    val problem = preview.firstOrNull { it.third != null }?.third
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renommer ${files.size} éléments") },
        text = {
            val focus = rememberFocus(mode, mode < 3)
            Column {
                Segmented(listOf("Numéroter", "Remplacer", "Ajouter", "Casse").mapIndexed { i, l -> i to l }, mode) { if (it != mode) { mode = it; a = ""; b = "" } }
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
                    else -> Choices(listOf(true to "MAJUSCULES", false to "minuscules"), b != "min", Modifier.padding(top = 12.dp)) { b = if (it) "" else "min" }
                }
                GroupLabel("Aperçu")
                Box(Modifier.clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 180.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                        items(preview.take(50)) { (f, n, p) ->
                            Text("${f.name}  →  $n", fontSize = 14.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                                color = if (p != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(rule) }, enabled = computed?.first == rule && problem == null && preview.any { it.first.name != it.second }) { Text("Renommer") } },
    )
}

/** Aucune appli pour ce type de fichier. */
@Composable
fun NoAppDialog(file: File, onDismiss: () -> Unit, onText: () -> Unit) {
    Alert(
        onDismissRequest = onDismiss,
        title = { Text("Aucune appli pour l'ouvrir") },
        text = { Text("Aucune appli installée ne sait ouvrir « ${file.name} ». Tu peux l'afficher comme du texte, ou installer une appli adaptée.") },
        confirmButton = { TextButton(onClick = onText) { Text("Ouvrir comme texte") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
        stacked = true,
    )
}
