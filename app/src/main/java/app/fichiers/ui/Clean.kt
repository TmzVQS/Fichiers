package app.fichiers.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fichiers.data.Entry
import app.fichiers.data.Fs
import app.fichiers.data.TrashItem
import app.fichiers.data.Trash
import app.fichiers.data.Volumes
import app.fichiers.service.Op
import app.fichiers.service.Operations
import java.io.File

/** Couleurs des familles dans la barre du stockage (ordre fixe ; texte toujours dans les couleurs du thème). */
private val SeriesColors = listOf(Color(0xFFE8604C), Color(0xFFB45ED0), Color(0xFFF0A23B), Color(0xFF4C8DF6), Color(0xFF3FB68B))

@Composable
fun CleanScreen(vm: MainViewModel) {
    val c = MaterialTheme.colorScheme
    val volumes by vm.volumes.collectAsState()
    val results by vm.clean.collectAsState()
    val progress by vm.cleanProgress.collectAsState()
    val breakdown by vm.breakdown.collectAsState()
    val heavy by vm.heavy.collectAsState()
    val trash by vm.trashSize.collectAsState()
    LaunchedEffect(Unit) { vm.analyze() }
    val internal = volumes.firstOrNull { it.primary }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Text("Nettoyer", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp))
        }
        if (internal != null) item {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerLow).padding(18.dp)) {
                Text("${Fs.formatSize(internal.used)} utilisés", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface)
                Text("sur ${Fs.formatSize(internal.total)} · ${Fs.formatSize(internal.free)} libres", fontSize = 14.sp, color = c.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                // Barre empilée : une couleur par famille, « Applis et système » en gris, le libre en fond
                val parts = breakdown.entries.toList()
                val known = parts.sumOf { it.value }
                val other = (internal.used - known).coerceAtLeast(0)
                val track = c.surfaceContainerHighest
                val otherColor = c.outline
                Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                    val total = internal.total.coerceAtLeast(1).toFloat()
                    drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
                    var x = 0f
                    val gap = 2.dp.toPx()
                    val segs = parts.mapIndexed { i, e -> SeriesColors[i % SeriesColors.size] to e.value } + (otherColor to other)
                    segs.forEach { (col, v) ->
                        val w = size.width * v / total
                        if (w > 0.5f) {
                            drawRoundRect(col, Offset(x, 0f), Size((w - gap).coerceAtLeast(1f), size.height), CornerRadius(4.dp.toPx()))
                            x += w
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                // Légende : une ligne par famille, la taille alignée à droite
                (parts.mapIndexed { i, e -> Triple(SeriesColors[i % SeriesColors.size], e.key, e.value) } + Triple(otherColor, "Applis et système", other)).forEach { (col, label, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(col))
                        Spacer(Modifier.width(10.dp))
                        Text(label, fontSize = 14.sp, color = c.onSurface, modifier = Modifier.weight(1f))
                        Text(Fs.formatSize(v), fontSize = 14.sp, color = c.onSurfaceVariant)
                    }
                }
            }
        }
        item { SectionTitle("Suggestions") }
        items(CleanKind.entries.toList()) { k ->
            val r = results[k]
            val busy = r == null || (k == CleanKind.DUPLICATES && progress != null)
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerLow)
                .clickable(enabled = r != null && r.entries.isNotEmpty() && !busy) { vm.push(Screen.CleanList(k)) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(k.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.onSurface)
                    Text(k.description, fontSize = 13.sp, color = c.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    when {
                        busy && k == CleanKind.DUPLICATES && progress != null -> {
                            LinearProgressIndicator({ progress ?: 0f }, Modifier.fillMaxWidth().padding(top = 4.dp))
                            Text("Recherche des doublons… ${((progress ?: 0f) * 100).toInt()} %", fontSize = 12.sp, color = c.onSurfaceVariant)
                        }
                        r == null -> Text("Analyse…", fontSize = 13.sp, color = c.primary)
                        r.entries.isEmpty() -> Text("Rien à signaler", fontSize = 13.sp, color = c.onSurfaceVariant)
                        else -> Text(
                            (if (k == CleanKind.DUPLICATES) "${r.groups.size} groupe${if (r.groups.size > 1) "s" else ""} · " else "${r.entries.size} élément${if (r.entries.size > 1) "s" else ""} · ") +
                                (if (k == CleanKind.EMPTY) "à ranger" else if (r.suggested.isNotEmpty()) "${Fs.formatSize(r.suggestedBytes)} à libérer" else Fs.formatSize(r.entries.sumOf { it.size })),
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.primary)
                    }
                }
                if (r != null && r.entries.isNotEmpty() && !busy) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerLow)
                .clickable { vm.push(Screen.Trash) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Delete, null, tint = c.onSurfaceVariant)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Corbeille", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.onSurface)
                    Text(trash?.let { if (it.first == 0) "Vide" else "${Fs.formatSize(it.second)} à libérer en la vidant" } ?: "…", fontSize = 13.sp, color = c.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
            }
        }
        item { SectionTitle("Dossiers les plus lourds") }
        val h = heavy
        if (h == null) item { Text("Calcul…", color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp)) }
        else {
            val max = h.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
            items(h) { (dir, size) ->
                Column(Modifier.fillMaxWidth().clickable { vm.selectTab(Tab.BROWSE); vm.openFolder(dir) }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(dir.path.removePrefix(Volumes.internalRoot.path).trim('/'), fontSize = 15.sp, color = c.onSurface, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        Text(Fs.formatSize(size), fontSize = 14.sp, color = c.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth(size.toFloat() / max).height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.primary))
                }
            }
        }
    }
}

/** Revue d'une suggestion : on coche ce qu'on veut supprimer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CleanListScreen(vm: MainViewModel, kind: CleanKind, onOpen: (Entry, List<Entry>) -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val results by vm.clean.collectAsState()
    val r = results[kind] ?: return
    // Gardé par l'appli : ouvrir un aperçu puis revenir ne recoche pas ce qu'on avait décoché
    var checked by remember(r) { mutableStateOf(vm.cleanChecked[kind]?.takeIf { it.first === r }?.second ?: r.suggested) }
    LaunchedEffect(checked) { vm.cleanChecked[kind] = r to checked }
    // « Tout » : pour les doublons, jamais toutes les copies d'un même fichier
    val everything = remember(r) { if (kind == CleanKind.DUPLICATES) r.suggested else r.entries.map { it.path }.toSet() }
    val (list, _) = rememberScroll(vm, "nettoyage:$kind", true)
    var confirm by remember { mutableStateOf(false) }
    val bytes = remember(r, checked) { r.entries.filter { it.path in checked }.sumOf { it.size } }
    /** Doublons dont plus aucun exemplaire ne resterait. */
    val lost = remember(r, checked) { r.groups.count { g -> g.all { it.path in checked } } }
    val trashOn by vm.store.useTrash.collectAsState()
    val useTrash = kind != CleanKind.EMPTY && trashOn
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            title = { Text(kind.title) },
            actions = {
                TextButton(onClick = { checked = if (checked.containsAll(everything)) emptySet() else everything }) {
                    Text(if (checked.containsAll(everything)) "Aucun" else "Tout")
                }
            },
        )
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(bottom = 16.dp)) {
            if (kind == CleanKind.DUPLICATES) {
                item { Text("Un exemplaire de chaque groupe est gardé (de préférence celui de l'appareil photo, sinon le plus ancien).", fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
                r.groups.forEachIndexed { gi, g ->
                    item(key = "g$gi") { Text("${g.size} copies · ${Fs.formatSize(g.first().size)} chacune", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = c.primary, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 2.dp)) }
                    items(g, key = { "d" + it.path }) { e -> CheckRow(e, e.path in checked, true, { onOpen(e, g) }) { on -> checked = if (on) checked + e.path else checked - e.path } }
                }
            } else items(r.entries, key = { it.path }) { e ->
                CheckRow(e, e.path in checked, kind != CleanKind.EMPTY, { if (!e.isDir) onOpen(e, r.entries) }) { on -> checked = if (on) checked + e.path else checked - e.path }
            }
        }
        Surface(tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (kind == CleanKind.EMPTY) "${checked.size} dossier${if (checked.size > 1) "s" else ""}" else "${checked.size} sélectionné${if (checked.size > 1) "s" else ""} · ${Fs.formatSize(bytes)}",
                    modifier = Modifier.weight(1f), color = c.onSurface)
                Button(onClick = { confirm = true }, enabled = checked.isNotEmpty()) { Text(if (useTrash) "Mettre à la corbeille" else "Supprimer") }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(if (useTrash) "Mettre à la corbeille ?" else "Supprimer ?") },
        text = { Text((if (useTrash) "${checked.size} élément(s), ${Fs.formatSize(bytes)}. Récupérable pendant 30 jours dans la corbeille ; vide-la pour libérer la place tout de suite."
            else "${checked.size} élément(s) seront supprimés.")
            + if (lost > 0) "\n\nAttention : tu as coché toutes les copies de $lost fichier(s). Il n'en restera aucune." else "") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            // Seulement ce qui existe toujours ; un dossier qui n'est plus vide est gardé. L'analyse est refaite ensuite.
            val files = checked.map { File(it) }.filter { it.exists() && (kind != CleanKind.EMPTY || app.fichiers.data.EmptyFolders.isEmpty(it)) }
            if (files.isNotEmpty()) Operations.start(context, Op.Delete(files, toTrash = useTrash)) else vm.analyze(force = true)
            vm.back()
        }) { Text("Confirmer", color = c.error) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annuler") } },
    )
}

@Composable
private fun CheckRow(e: Entry, checked: Boolean, showSize: Boolean, onOpen: () -> Unit, onCheck: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        FileThumb(e.file, e.isDir, 44.dp, date = e.modified)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, fontSize = 15.sp, color = c.onSurface, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text((e.file.parent?.removePrefix(Volumes.internalRoot.path)?.trim('/')?.ifBlank { "Racine" } ?: "") +
                (if (showSize) " · ${Fs.formatSize(e.size)}" else "") + " · " + formatDate(e.modified),
                fontSize = 12.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Checkbox(checked, onCheck)
    }
}

/** Corbeille : restaurer, supprimer définitivement, vider. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(vm: MainViewModel) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val items by vm.trash.collectAsState()
    LaunchedEffect(Unit) { vm.loadTrash() }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmPurge by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(selected.isNotEmpty()) { selected = emptySet() }
    val list = items.orEmpty()
    val chosen = list.filter { it.id in selected }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { if (selected.isNotEmpty()) selected = emptySet() else vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            title = { Text(if (selected.isEmpty()) "Corbeille" else "${selected.size}") },
            actions = {
                if (selected.isNotEmpty()) {
                    IconButton(onClick = { Operations.start(context, Op.Restore(chosen)); selected = emptySet() }) { Icon(Icons.Rounded.Restore, "Restaurer") }
                    IconButton(onClick = { confirmPurge = true }) { Icon(Icons.Rounded.DeleteForever, "Supprimer définitivement") }
                } else if (list.isNotEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text("Vider") }
            },
        )
        Text("Les éléments sont supprimés pour de bon après 30 jours.", fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        when {
            items == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            list.isEmpty() -> EmptyState(Icons.Rounded.TaskAlt, "La corbeille est vide")
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                items(list, key = { it.id }) { item -> TrashRow(item, item.id in selected) { selected = if (item.id in selected) selected - item.id else selected + item.id } }
            }
        }
    }
    if (confirmPurge) AlertDialog(
        onDismissRequest = { confirmPurge = false },
        title = { Text("Supprimer pour de bon ?") },
        text = { Text("${chosen.size} élément(s), ${Fs.formatSize(chosen.sumOf { it.size })}. Ce n'est pas réversible.") },
        confirmButton = { TextButton(onClick = { confirmPurge = false; Operations.start(context, Op.Purge(chosen)); selected = emptySet() }) { Text("Supprimer", color = c.error) } },
        dismissButton = { TextButton(onClick = { confirmPurge = false }) { Text("Annuler") } },
    )
    if (confirmEmpty) AlertDialog(
        onDismissRequest = { confirmEmpty = false },
        title = { Text("Vider la corbeille ?") },
        text = { Text("${list.size} élément(s), ${Fs.formatSize(list.sumOf { it.size })}, seront supprimés pour de bon.") },
        confirmButton = { TextButton(onClick = { confirmEmpty = false; Operations.start(context, Op.Purge(list)) }) { Text("Vider", color = c.error) } },
        dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Annuler") } },
    )
}

@Composable
private fun TrashRow(item: TrashItem, selected: Boolean, onToggle: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val daysLeft = ((Trash.KEEP_MS - (System.currentTimeMillis() - item.deletedAt) + 86_399_999L) / 86_400_000L).coerceAtLeast(0)
    Row(Modifier.fillMaxWidth().background(if (selected) c.secondaryContainer else Color.Transparent).clickable(onClick = onToggle)
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        FileThumb(item.payload, item.isDir, 44.dp, kindName = item.name)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, fontSize = 15.sp, color = c.onSurface, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text("De ${File(item.originalPath).parentFile?.name ?: "?"} · ${Fs.formatSize(item.size)} · encore $daysLeft j",
                fontSize = 12.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Checkbox(selected, { onToggle() })
    }
}
