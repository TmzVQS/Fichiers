package app.fichiers.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.LinearProgressIndicator
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fichiers.BuildConfig
import app.fichiers.update.Updater

@Composable
internal fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = c.onSurface)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = c.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val hidden by vm.store.showHidden.collectAsState()
    val sizes by vm.store.folderSizes.collectAsState()
    val trash by vm.store.useTrash.collectAsState()
    val auto by vm.store.autoCheckUpdates.collectAsState()
    val update by vm.updater.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } }, title = { Text("Réglages") })
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                SectionTitle("Affichage")
                SwitchRow("Fichiers cachés", "Ceux dont le nom commence par un point", hidden) { vm.store.setShowHidden(it) }
                SwitchRow("Taille des dossiers", "Calculée dans les listes (plus lent sur les gros dossiers)", sizes) { vm.store.setFolderSizes(it) }
                SectionTitle("Recherche")
                val inside by vm.store.contentOn.collectAsState()
                Row(Modifier.fillMaxWidth().clickable { vm.push(Screen.ContentSearch) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Recherche dans le contenu", fontSize = 16.sp, color = c.onSurface)
                        Text(if (inside) "Allumée : le texte des documents, scans et photos est cherché aussi" else "Éteinte : seuls les noms de fichiers sont cherchés", fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
                }
                SectionTitle("Suppression")
                SwitchRow("Corbeille", if (trash) "Supprimer met à la corbeille : récupérable 30 jours" else "Supprimer efface tout de suite, pour de bon", trash) { vm.store.setUseTrash(it) }
                SectionTitle("Accès aux fichiers")
                val granted = Environment.isExternalStorageManager()
                Row(Modifier.fillMaxWidth().clickable {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Column {
                        Text("Accès à tous les fichiers", fontSize = 16.sp, color = c.onSurface)
                        Text(if (granted) "Autorisé" else "Refusé : Fichiers ne peut rien afficher", fontSize = 13.sp, color = if (granted) c.onSurfaceVariant else c.error)
                    }
                }
                SectionTitle("Mises à jour de Fichiers")
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Version ${BuildConfig.VERSION_NAME}", fontSize = 16.sp, color = c.onSurface)
                        Text(when (val u = update) {
                            Updater.State.UpToDate -> "Fichiers est à jour."
                            is Updater.State.Error -> "Vérification impossible : ${u.message}"
                            is Updater.State.Available -> u.note ?: "Version ${u.release.version} disponible"
                            else -> "Depuis les versions publiées sur GitHub"
                        }, fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                    when (val u = update) {
                        Updater.State.Checking, Updater.State.Installing -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        is Updater.State.Downloading -> Text("${(u.progress * 100).toInt()} %", color = c.primary)
                        is Updater.State.Available -> TextButton(onClick = { vm.installUpdate(u.release) }) { Text("Installer") }
                        else -> TextButton(onClick = vm::checkUpdate) { Text("Rechercher") }
                    }
                }
                // Où en est l'installation : barre et pourcentage, puis confirmation d'Android
                when (val u = update) {
                    is Updater.State.Downloading -> Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                        Text("Téléchargement de la version ${u.release.version} : ${(u.progress * 100).toInt()} %", fontSize = 13.sp, color = c.primary)
                        LinearProgressIndicator({ u.progress }, Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                    Updater.State.Installing -> Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Installation… confirme dans la fenêtre d'Android si elle s'affiche.", fontSize = 13.sp, color = c.primary)
                    }
                    else -> {}
                }
                // Ce qu'apporte la mise à jour (toutes les versions depuis celle installée)
                (update as? Updater.State.Available)?.release?.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                        Text("Ce qu'apporte la mise à jour", fontSize = 13.sp, color = c.primary)
                        Text(notes.replace(Regex("(?m)^- "), "• "), fontSize = 14.sp, color = c.onSurface, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                SwitchRow("Vérifier à l'ouverture", null, auto) { vm.store.setAutoCheckUpdates(it) }
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Fichiers ne contient ni publicité ni pistage, et n'envoie rien sur tes fichiers. Il ne se connecte à Internet que pour " +
                    "vérifier et télécharger ses propres mises à jour (sur GitHub), ce que tu peux couper ci-dessus.",
                    fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}
