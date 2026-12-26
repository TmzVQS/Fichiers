package app.fichiers.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fichiers.BuildConfig
import app.fichiers.update.Updater

private val looks = listOf("auto" to "Système", "light" to "Clair", "dark" to "Sombre")

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val hidden by vm.store.showHidden.collectAsState()
    val sizes by vm.store.folderSizes.collectAsState()
    val trash by vm.store.useTrash.collectAsState()
    val auto by vm.store.autoCheckUpdates.collectAsState()
    val inside by vm.store.contentOn.collectAsState()
    val photos by vm.store.contentPhotos.collectAsState()
    val theme by vm.store.theme.collectAsState()
    val update by vm.updater.state.collectAsState()
    var look by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } }, title = { Text("Réglages") })
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPad.current)) {
            item {
                GroupLabel("Affichage")
                MenuCard {
                    MenuRow(Icons.Rounded.LightMode, Color(0xFF3557D6), "Apparence", value = looks.firstOrNull { it.first == theme }?.second) { look = true }
                }
                Spacer(Modifier.height(12.dp))
                MenuCard(inset = 16.dp) {
                    SwitchRow("Fichiers cachés", "Ceux dont le nom commence par un point", hidden) { vm.store.setShowHidden(it) }
                    SwitchRow("Taille des dossiers", "Calculée dans les listes (plus lent sur les gros dossiers)", sizes) { vm.store.setFolderSizes(it) }
                }
            }
            item {
                GroupLabel("Recherche")
                MenuCard {
                    MenuRow(Icons.Rounded.FindInPage, Color(0xFF0E8C8A), "Recherche dans le contenu",
                        if (inside) if (photos) "Allumée : le texte des documents et ce que montrent les photos" else "Allumée : le texte des documents, scans et photos est cherché aussi" else "Éteinte : seuls les noms de fichiers sont cherchés") { vm.push(Screen.ContentSearch) }
                }
            }
            item {
                GroupLabel("Suppression")
                MenuCard(inset = 16.dp) { SwitchRow("Corbeille", if (trash) "Supprimer met à la corbeille : récupérable 30 jours" else "Supprimer efface tout de suite, pour de bon", trash) { vm.store.setUseTrash(it) } }
            }
            item {
                GroupLabel("Accès aux fichiers")
                val granted = Environment.isExternalStorageManager()
                MenuCard {
                    MenuRow(Icons.Rounded.FolderOpen, if (granted) Color(0xFF248A3D) else Color(0xFFC6001A), "Accès à tous les fichiers", if (granted) "Autorisé" else "Refusé : Fichiers ne peut rien afficher") {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
                    }
                }
            }
            item {
                GroupLabel("Mises à jour de Fichiers")
                MenuCard(inset = 16.dp) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Version ${BuildConfig.VERSION_NAME}")
                            Text(when (val u = update) {
                                Updater.State.UpToDate -> "Fichiers est à jour."
                                is Updater.State.Error -> "Vérification impossible : ${u.message}"
                                is Updater.State.Available -> u.note ?: "Version ${u.release.version} disponible"
                                else -> "Depuis les versions publiées sur GitHub"
                            }, fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(12.dp))
                        when (val u = update) {
                            Updater.State.Checking, Updater.State.Installing -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            is Updater.State.Downloading -> Text("${(u.progress * 100).toInt()} %", color = c.primary)
                            is Updater.State.Available -> TextButton(onClick = { vm.installUpdate(u.release) }) { Text("Installer") }
                            else -> TextButton(onClick = vm::checkUpdate) { Text("Rechercher") }
                        }
                    }
                    // Où en est l'installation : barre et pourcentage, puis confirmation d'Android
                    when (val u = update) {
                        is Updater.State.Downloading -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text("Téléchargement de la version ${u.release.version} : ${(u.progress * 100).toInt()} %", fontSize = 13.sp, lineHeight = 17.sp, color = c.primary)
                            LinearProgressIndicator({ u.progress }, Modifier.fillMaxWidth().padding(top = 6.dp))
                        }
                        Updater.State.Installing -> Text("Installation… confirme dans la fenêtre d'Android si elle s'affiche.", fontSize = 13.sp, lineHeight = 17.sp, color = c.primary,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
                        else -> {}
                    }
                    // Ce qu'apporte la mise à jour (toutes les versions depuis celle installée)
                    (update as? Updater.State.Available)?.release?.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text("Ce qu'apporte la mise à jour", fontSize = 13.sp, lineHeight = 17.sp, color = c.primary)
                            Text(notes.replace(Regex("(?m)^- "), "• "), fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                    SwitchRow("Vérifier à l'ouverture", null, auto) { vm.store.setAutoCheckUpdates(it) }
                }
                Footnote("Fichiers ne contient ni publicité ni pistage, et n'envoie rien sur tes fichiers. Il ne se connecte à Internet que pour " +
                    "vérifier et télécharger ses propres mises à jour (sur GitHub), ce que tu peux couper ci-dessus.")
            }
        }
    }
    if (look) AlertDialog(onDismissRequest = { look = false }, title = { Text("Apparence") },
        text = { Choices(looks, theme, detail = { if (it == "auto") "Suit le réglage du téléphone" else null }) { vm.store.setTheme(it) } })
}
