package app.fichiers.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fichiers.content.Query
import app.fichiers.data.Fs
import app.fichiers.data.Volumes
import app.fichiers.service.plural
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Passage trouvé dans un document, mots cherchés en gras. */
@Composable
internal fun excerpt(snippet: String): AnnotatedString {
    val c = MaterialTheme.colorScheme
    return remember(snippet, c) {
        buildAnnotatedString {
            Query.pieces(snippet).forEach { (text, found) ->
                if (found) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = c.primary)) { append(text) } else append(text)
            }
        }
    }
}

/** Sous une recherche sans résultat : la fonction existe, éteinte. */
@Composable
internal fun OfferContentSearch(onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerLow).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.FindInPage, null, tint = c.primary)
        Spacer(Modifier.width(14.dp))
        Column {
            Text("Chercher aussi dans le contenu", fontSize = 16.sp, color = c.onSurface)
            Text("Retrouver une facture ou un scan par ce qui est écrit dedans", fontSize = 13.sp, color = c.onSurfaceVariant)
        }
    }
}

private data class FolderChoice(val path: String, val title: String, val subtitle: String?)

/** Dossiers proposés : ceux à la racine de chaque stockage, et les fichiers reçus par messagerie. */
private fun folderChoices(context: android.content.Context, chosen: List<String>): List<FolderChoice> {
    val volumes = Volumes.list(context)
    val out = ArrayList<FolderChoice>()
    for (v in volumes) {
        val where = if (v.primary) null else v.name
        Fs.list(v.root, false).filter { it.isDirectory && it.name != "Android" && !Fs.isSymlink(it) }
            .sortedWith(compareBy(Fs.naturalOrder) { it.name }).forEach { out += FolderChoice(it.path, folderLabel(it.name), where) }
        File(v.root, "Android/media").takeIf { it.isDirectory }?.let { out += FolderChoice(it.path, "Messageries", "Fichiers reçus par WhatsApp et d'autres applis" + (where?.let { w -> " · $w" } ?: "")) }
    }
    // Choisi, mais absent pour l'instant (carte SD retirée, dossier pas encore créé)
    chosen.filter { p -> out.none { it.path == p } }.forEach { out += FolderChoice(it, folderLabel(File(it).name), "Absent pour l'instant") }
    return out
}

private fun folderLabel(name: String) = when (name) { "Download" -> "Téléchargements (Download)"; "DCIM" -> "Appareil photo (DCIM)"; "Pictures" -> "Images (Pictures)"; else -> name }

/** Réglages de la recherche dans le contenu : explication, progression, dossiers, effacement. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContentSearchScreen(vm: MainViewModel) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val on by vm.store.contentOn.collectAsState()
    val paused by vm.store.contentPaused.collectAsState()
    val chosen by vm.store.contentFolders.collectAsState()
    val s by vm.content.status.collectAsState()
    var erase by remember { mutableStateOf(false) }
    val first = remember { chosen }
    val folders by produceState<List<FolderChoice>>(emptyList()) { value = withContext(Dispatchers.IO) { folderChoices(context, first) } }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { vm.content.refresh() } }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            // Rapetisse avec un gros texte plutôt que d'être coupé
            title = { Text("Recherche dans le contenu", maxLines = 1, softWrap = false,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 22.sp, stepSize = 1.sp)) })
        LazyColumn(contentPadding = PaddingValues(bottom = 48.dp)) {
            item {
                SwitchRow("Chercher dans le contenu", "Tape « facture EDF » : le document sort, même s'il s'appelle IMG_2031.jpg", on) { vm.content.setOn(it) }
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Fichiers lit le texte des PDF, des documents (Word, LibreOffice, tableurs, texte) et ce qui est écrit sur les scans, photos et captures d'écran.",
                        "Tout se fait sur ce téléphone, rien n'est envoyé. Le texte lu est gardé dans la mémoire privée de l'appli, jamais dans les sauvegardes.",
                        "Le coffre-fort, la corbeille, les fichiers cachés et les dossiers masqués aux galeries (.nomedia) ne sont jamais lus.",
                        "L'analyse avance quand Fichiers est ouvert, ou en charge. La première fois peut être longue s'il y a beaucoup de photos.",
                    ).forEach { Text(it, fontSize = 14.sp, color = c.onSurfaceVariant) }
                }
            }
            if (on || (s.indexed ?: 0) > 0) item {
                SectionTitle("Index")
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    val left = s.total - s.done
                    Text(when {
                        !on -> "Éteint"
                        paused -> "En pause"
                        s.running -> "Analyse : ${s.done} sur ${s.total}"
                        s.lowBattery -> "En attente : reprendra en charge"
                        left > 0 -> "En attente : encore ${plural(left, "fichier")}"
                        else -> "À jour"
                    }, fontSize = 16.sp, color = c.onSurface)
                    if (on && s.running) {
                        LinearProgressIndicator({ if (s.total == 0) 0f else s.done.toFloat() / s.total }, Modifier.fillMaxWidth().padding(vertical = 8.dp), drawStopIndicator = {})
                        Text(s.current.orEmpty(), fontSize = 13.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    }
                    s.indexed?.let { n ->
                        Text(if (n == 0) "Aucun document dans l'index" else "${plural(n, "document")} avec du texte · ${Fs.formatSize(s.bytes)}", fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (on) OutlinedButton(onClick = { vm.content.setPaused(!paused) }) { Text(if (paused) "Reprendre" else "Mettre en pause") }
                        OutlinedButton(onClick = { erase = true }) { Text("Effacer l'index") }
                    }
                }
            }
            item { SectionTitle("Dossiers analysés") }
            items(folders, key = { it.path }) { f ->
                val checked = f.path in chosen
                fun toggle() = vm.content.setFolders(if (checked) chosen - f.path else chosen + f.path)
                Row(Modifier.fillMaxWidth().clickable { toggle() }.padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.title, fontSize = 16.sp, color = c.onSurface)
                        if (f.subtitle != null) Text(f.subtitle, fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                    Checkbox(checked, { toggle() })
                }
            }
        }
    }
    if (erase) AlertDialog(onDismissRequest = { erase = false },
        title = { Text("Effacer l'index ?") },
        text = { Text("Le texte lu est effacé et la recherche dans le contenu s'éteint. Tes fichiers ne changent pas.") },
        confirmButton = { TextButton(onClick = { erase = false; vm.content.erase() }) { Text("Effacer") } },
        dismissButton = { TextButton(onClick = { erase = false }) { Text("Annuler") } })
}
