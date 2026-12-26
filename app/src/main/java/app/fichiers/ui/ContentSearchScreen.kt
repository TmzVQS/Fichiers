package app.fichiers.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fichiers.content.ContentSearch
import app.fichiers.content.Query
import app.fichiers.data.Fs
import app.fichiers.data.Volumes
import app.fichiers.service.plural
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
/** [photos] : le contenu est déjà cherché, il reste à proposer les photos. */
internal fun OfferContentSearch(photos: Boolean, onClick: () -> Unit) {
    MenuCard(Modifier.padding(horizontal = 16.dp)) {
        if (photos) MenuRow(Icons.Rounded.ImageSearch, Color(0xFFB4488F), "Retrouver aussi les photos", "Par ce qu'elles montrent : « plage », « chien », « voiture rouge »…", onClick = onClick)
        else MenuRow(Icons.Rounded.FindInPage, Color(0xFF0E8C8A), "Chercher aussi dans le contenu", "Retrouver une facture ou un scan par ce qui est écrit dedans", onClick = onClick)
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
    val background by vm.store.contentBackground.collectAsState()
    val chosen by vm.store.contentFolders.collectAsState()
    val s by vm.content.status.collectAsState()
    val photos by vm.store.contentPhotos.collectAsState()
    val fetch by vm.content.fetch.collectAsState()
    var erase by remember { mutableStateOf(false) }
    val first = remember { chosen }
    val folders by produceState<List<FolderChoice>>(emptyList()) { value = withContext(Dispatchers.IO) { folderChoices(context, first) } }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { vm.content.refresh() } }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            // Rapetisse avec un gros texte plutôt que d'être coupé
            title = { Text("Recherche dans le contenu", maxLines = 1, softWrap = false,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 17.sp, stepSize = 1.sp)) })
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPad.current)) {
            item {
                Spacer(Modifier.height(8.dp))
                MenuCard(inset = 16.dp) { SwitchRow("Chercher dans le contenu", "Tape « facture EDF » : le document sort, même s'il s'appelle IMG_2031.jpg", on) { vm.content.setOn(it) }
                    if (on && vm.content.photosSupported) SwitchRow("Reconnaître les photos", "Tape « plage », « chien » ou « voiture rouge » : les photos qui en montrent sortent. Télécharge 90 Mo, une seule fois.", photos) { vm.content.setPhotos(it) }
                    if (on) SwitchRow("Continuer appli fermée", "Notification discrète, sans son, avec l'avancement", background) { vm.content.setBackground(it) } }
                val f = fetch
                if (on && photos && f != ContentSearch.Fetch.Idle) { Spacer(Modifier.height(12.dp)); SoftCard {
                    if (f is ContentSearch.Fetch.Running) {
                        Text("Téléchargement : ${(f.progress * 100).toInt()} %", fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator({ f.progress }, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        Text("Tu peux quitter l'appli : il continue, avec une notification. L'analyse des photos commencera juste après.", fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant)
                    } else {
                        Text("Téléchargement interrompu", fontWeight = FontWeight.SemiBold)
                        Text("Vérifie la connexion et la place libre (90 Mo). Il reprendra où il en était.", fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant)
                        OutlinedButton(onClick = { vm.content.fetchModel() }, modifier = Modifier.padding(top = 10.dp)) { Text("Réessayer") }
                    }
                } }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Fichiers lit le texte des PDF, des documents (Word, LibreOffice, tableurs, texte) et ce qui est écrit sur les scans, photos et captures d'écran.",
                        "Tout se fait sur ce téléphone, aucune photo ni aucun document n'est envoyé. Ce qui est lu est gardé dans la mémoire privée de l'appli, jamais dans les sauvegardes.",
                        "Le coffre-fort, la corbeille, les fichiers cachés et les dossiers masqués aux galeries (.nomedia) ne sont jamais lus.",
                        (if (background) "L'analyse commence quand Fichiers est ouvert et continue quand tu le quittes, à un rythme ménagé (pause si le téléphone chauffe, arrêt si la batterie est faible). Coupée par Android, elle repart seule. Elle avance aussi en charge."
                        else "L'analyse avance quand Fichiers est ouvert, ou en charge.") + " La première fois peut être longue s'il y a beaucoup de photos.",
                    ).forEach { Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = c.onSurfaceVariant) }
                }
            }
            if (on || (s.indexed ?: 0) > 0) item {
                GroupLabel("Index")
                SoftCard {
                    val left = s.total - s.done
                    Text(when {
                        !on -> "Éteint"
                        paused -> "En pause"
                        s.running -> "Analyse : ${s.done} sur ${s.total}"
                        s.lowBattery -> "En attente : reprendra en charge"
                        left > 0 -> "En attente : encore ${plural(left, "fichier")}"
                        else -> "À jour"
                    }, fontWeight = FontWeight.SemiBold)
                    if (on && s.running) {
                        LinearProgressIndicator({ if (s.total == 0) 0f else s.done.toFloat() / s.total }, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        Text(s.current.orEmpty(), fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    }
                    s.indexed?.let { n ->
                        Text(if (n == 0 && s.photos == 0) "Aucun document dans l'index" else "${plural(n, "document")} avec du texte" + (if (s.photos > 0) " · ${plural(s.photos, "photo")} à retrouver" else "") + " · ${Fs.formatSize(s.bytes)}", fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant)
                    }
                    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (on) OutlinedButton(onClick = { vm.content.setPaused(!paused) }) { Text(if (paused) "Reprendre" else "Mettre en pause") }
                        OutlinedButton(onClick = { erase = true }) { Text("Effacer l'index") }
                    }
                }
            }
            item { GroupLabel("Dossiers analysés") }
            itemsIndexed(folders, key = { _, f -> f.path }) { i, f ->
                val checked = f.path in chosen
                Row(Modifier.groupPart(i == 0, i == folders.lastIndex, side = 0.dp).toggleable(checked, role = androidx.compose.ui.semantics.Role.Checkbox) { vm.content.setFolders(if (checked) chosen - f.path else chosen + f.path) }
                    .heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.title)
                        if (f.subtitle != null) Text(f.subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(12.dp)); Checkbox(checked, null)
                }
            }
        }
    }
    if (erase) Alert(onDismissRequest = { erase = false }, danger = true,
        title = { Text("Effacer l'index ?") },
        text = { Text("Tout ce qui a été lu est effacé (et le téléchargement de 90 Mo, s'il a été fait), et la recherche dans le contenu s'éteint. Tes fichiers ne changent pas.") },
        confirmButton = { TextButton(onClick = { erase = false; vm.content.erase() }) { Text("Effacer") } },
        dismissButton = { TextButton(onClick = { erase = false }) { Text("Annuler") } })
}
