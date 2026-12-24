package app.fichiers.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fichiers.data.Category
import app.fichiers.data.Entry
import app.fichiers.data.Fs
import app.fichiers.data.Kind
import app.fichiers.data.Volumes
import java.io.File

/** Écran d'accueil de « Parcourir ». */
@Composable
fun HomeScreen(vm: MainViewModel, onOpen: (Entry, List<Entry>) -> Unit, showDialog: (DialogState) -> Unit) {
    val c = MaterialTheme.colorScheme
    val volumes by vm.volumes.collectAsState()
    val recent by vm.recent.collectAsState()
    val stats by vm.categoryStats.collectAsState()
    val favorites by vm.store.favorites.collectAsState()
    val trash by vm.trashSize.collectAsState()
    LaunchedEffect(Unit) { vm.loadHome() }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Fichiers", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.push(Screen.Settings) }) { Icon(Icons.Rounded.Settings, "Réglages") }
            }
            // Barre de recherche
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp))
                .background(c.surfaceContainerHigh).clickable { vm.push(Screen.Search) }.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = c.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text("Rechercher dans le téléphone", color = c.onSurfaceVariant, fontSize = 16.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        item {
            SectionTitle("Catégories")
            Column(Modifier.padding(horizontal = 12.dp)) {
                Category.entries.chunked(2).forEach { row ->
                    Row {
                        row.forEach { cat ->
                            val s = stats[cat]
                            Row(Modifier.weight(1f).padding(4.dp).clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerLow)
                                .clickable { vm.push(Screen.CategoryList(cat)) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                KindBadge(cat.kind, 40.dp)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    // Une ligne qui rapetisse avec un gros texte (« Téléchargés » ne se coupe plus en « Téléchar »)
                                    androidx.compose.foundation.text.BasicText(cat.label, maxLines = 1, softWrap = false,
                                        style = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.onSurface),
                                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 15.sp, stepSize = 0.5.sp))
                                    Text(if (s == null) "…" else Fs.formatSize(s.second), fontSize = 12.sp, color = c.onSurfaceVariant)
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            SectionTitle("Stockage")
            volumes.forEach { v ->
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(c.surfaceContainerLow).clickable { vm.openFolder(v.root) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (v.primary) Icons.Rounded.PhoneAndroid else if (v.removable && v.name.contains("USB", true)) Icons.Rounded.Usb else Icons.Rounded.SdCard,
                        null, tint = c.primary, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(v.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.onSurface)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator({ if (v.total > 0) v.used.toFloat() / v.total else 0f }, Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            drawStopIndicator = {})
                        Spacer(Modifier.height(4.dp))
                        Text("${Fs.formatSize(v.free)} libres sur ${Fs.formatSize(v.total)}", fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
                }
            }
        }
        if (favorites.isNotEmpty()) item {
            SectionTitle("Favoris")
            favorites.forEach { path ->
                val f = File(path)
                Row(Modifier.fillMaxWidth().clickable {
                    if (f.isDirectory) vm.openFolder(f) else if (f.exists()) onOpen(Entry.of(f), listOf(Entry.of(f)))
                }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box { FileThumb(f, f.isDirectory, 40.dp); Icon(Icons.Rounded.Star, null, tint = Color(0xFFF2B600), modifier = Modifier.align(Alignment.BottomEnd).size(14.dp)) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontSize = 15.sp, color = if (f.exists()) c.onSurface else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (f.exists()) Volumes.pretty(LocalContext.current, f.parentFile ?: f) else "Introuvable", fontSize = 12.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!f.exists()) IconButton(onClick = { vm.store.toggleFavorite(path) }) { Icon(Icons.Rounded.Close, "Retirer") }
                }
            }
        }
        val rec = recent
        if (!rec.isNullOrEmpty()) item {
            SectionTitle("Récents")
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(rec, key = { it.path }) { e ->
                    Column(Modifier.width(96.dp).clip(RoundedCornerShape(14.dp)).clickable { onOpen(e, rec) }) {
                        FileThumb(e.file, false, 96.dp, corner = 14.dp, date = e.modified)
                        Text(e.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, color = c.onSurface, modifier = Modifier.padding(top = 4.dp))
                        Text(formatDate(e.modified), fontSize = 11.sp, maxLines = 1, color = c.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            SectionTitle("Autres")
            Row(Modifier.fillMaxWidth().clickable { vm.push(Screen.Trash) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Delete, null, tint = c.onSurfaceVariant)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("Corbeille", fontSize = 16.sp, color = c.onSurface)
                    Text(trash?.let { if (it.first == 0) "Vide" else "${it.first} élément${if (it.first > 1) "s" else ""} · ${Fs.formatSize(it.second)}" } ?: "…",
                        fontSize = 13.sp, color = c.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant)
            }
        }
    }
}

/** Contenu d'un dossier. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(vm: MainViewModel, path: String, onOpen: (Entry, List<Entry>) -> Unit, showDialog: (DialogState) -> Unit, onVault: (List<File>) -> Unit) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val dir = File(path)
    val folders by vm.folders.collectAsState()
    val details by vm.details.collectAsState()
    val selection by vm.selection.collectAsState()
    val grid by vm.store.grid.collectAsState()
    val hidden by vm.store.showHidden.collectAsState()
    val favorites by vm.store.favorites.collectAsState()
    val state = folders[path]
    val entries = remember(state) { state?.entries.orEmpty().filter(vm::accepts) }
    val saved = vm.scrollMemory[path]
    val listState = rememberLazyListState(saved?.first ?: 0, saved?.second ?: 0)
    val gridState = rememberLazyGridState(saved?.first ?: 0, saved?.second ?: 0)
    LaunchedEffect(path) { vm.loadFolder(path) }
    DisposableEffect(path) {
        onDispose {
            vm.scrollMemory[path] = if (grid) gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
            else listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
    }
    val volume = remember(path) { Volumes.of(context, dir) }
    var menu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) SelectionBar(vm, entries, showDialog, onVault)
        else TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            title = { Text(if (volume != null && volume.root.path == path) volume.name else dir.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            actions = {
                IconButton(onClick = { vm.push(Screen.Search) }) { Icon(Icons.Rounded.Search, "Rechercher") }
                IconButton(onClick = { vm.store.setGrid(!grid) }) { Icon(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, if (grid) "Liste" else "Grille") }
                IconButton(onClick = { showDialog(DialogState.Sort) }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Trier") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Plus") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Nouveau dossier") }, { menu = false; showDialog(DialogState.NewFolder(dir)) })
                        DropdownMenuItem({ Text("Nouveau fichier texte") }, { menu = false; showDialog(DialogState.NewFile(dir)) })
                        DropdownMenuItem({ Text(if (hidden) "Masquer les fichiers cachés" else "Afficher les fichiers cachés") }, { menu = false; vm.store.setShowHidden(!hidden) })
                        DropdownMenuItem({ Text(if (path in favorites) "Retirer des favoris" else "Ajouter aux favoris") }, { menu = false; vm.store.toggleFavorite(path) })
                        DropdownMenuItem({ Text("Raccourci sur l'écran d'accueil") }, { menu = false; app.fichiers.Opener.pinFolder(context, dir) })
                        DropdownMenuItem({ Text("Tout sélectionner") }, { menu = false; vm.selectAll(entries.map { it.path }) })
                        DropdownMenuItem({ Text("Propriétés") }, { menu = false; showDialog(DialogState.Properties(listOf(dir))) })
                    }
                }
            },
        )
        Breadcrumbs(vm, dir)
        when {
            state == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error != null -> EmptyState(Icons.Rounded.FolderOff, state.error)
            else -> EntryList(entries, details, selection, grid,
                onClick = { e -> onOpen(e, entries) }, onLongClick = { e -> vm.toggleSelect(e.path) },
                listState = listState, gridState = gridState,
                header = if (entries.isEmpty()) ({ EmptyState(Icons.Rounded.CreateNewFolder, "Dossier vide", "Utilise ⋮ › Nouveau dossier, ou colle des fichiers ici.") }) else null)
        }
    }
}

/** Position d'une liste, retrouvée au retour (après avoir ouvert une photo, par exemple). */
@Composable
internal fun rememberScroll(vm: MainViewModel, key: String, loaded: Boolean): Pair<androidx.compose.foundation.lazy.LazyListState, androidx.compose.foundation.lazy.grid.LazyGridState> {
    val saved = vm.scrollMemory[key]
    val list = androidx.compose.runtime.key(key) { rememberLazyListState(saved?.first ?: 0, saved?.second ?: 0) }
    val grid = androidx.compose.runtime.key(key) { rememberLazyGridState(saved?.first ?: 0, saved?.second ?: 0) }
    DisposableEffect(key, loaded) {
        onDispose {
            if (loaded) vm.scrollMemory[key] = if (grid.layoutInfo.totalItemsCount > 0) grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset
                else list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
        }
    }
    return list to grid
}

/** Chemin du dossier, chaque étape cliquable. */
@Composable
private fun Breadcrumbs(vm: MainViewModel, dir: File) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val volume = remember(dir.path) { Volumes.of(context, dir) }
    val steps = remember(dir.path) {
        val out = mutableListOf<File>()
        var f: File? = dir
        while (f != null) { out.add(0, f); if (volume != null && f.path == volume.root.path) break; f = f.parentFile }
        out
    }
    val scroll = rememberScrollState()
    LaunchedEffect(dir.path) { scroll.scrollTo(scroll.maxValue) }
    LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { i, f ->
            val last = i == steps.lastIndex
            Text(if (i == 0 && volume != null) volume.name else f.name, fontSize = 13.sp,
                color = if (last) c.primary else c.onSurfaceVariant, fontWeight = if (last) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !last) { vm.openFolder(f) }.padding(horizontal = 6.dp, vertical = 6.dp))
            if (!last) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
    }
}

/** Une catégorie (Images, Documents…), avec un filtre par dossier. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(vm: MainViewModel, category: Category, onOpen: (Entry, List<Entry>) -> Unit, showDialog: (DialogState) -> Unit, onVault: (List<File>) -> Unit) {
    val all by vm.categories.collectAsState()
    val selection by vm.selection.collectAsState()
    val details by vm.details.collectAsState()
    val gridPref by vm.store.grid.collectAsState()
    LaunchedEffect(category) { vm.loadCategory(category) }
    val entries = all[category]
    var folder by remember(category) { mutableStateOf(vm.categoryFolder[category]) }
    val folders = remember(entries) {
        entries.orEmpty().groupingBy { it.file.parentFile?.name ?: "" }.eachCount().entries.sortedByDescending { it.value }.take(8).map { it.key }
    }
    val shown = remember(entries, folder) { entries.orEmpty().filter(vm::accepts).let { list -> if (folder == null) list else list.filter { it.file.parentFile?.name == folder } } }
    // Retour d'une photo : on retrouve l'endroit (et le dossier filtré) où l'on était
    val (listState, gridState) = rememberScroll(vm, "catégorie:$category", entries != null)
    val grid = gridPref || category == Category.IMAGES || category == Category.VIDEOS
    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) SelectionBar(vm, shown, showDialog, onVault)
        else TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            title = { Text(category.label) },
            actions = { if (entries != null) Text("${shown.size}  ", color = MaterialTheme.colorScheme.onSurfaceVariant) },
        )
        if (entries == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); return@Column }
        if (folders.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(folder == null, { folder = null; vm.categoryFolder.remove(category) }, { Text("Tout") })
            folders.forEach { name -> FilterChip(folder == name, { folder = if (folder == name) null else name; if (folder == null) vm.categoryFolder.remove(category) else vm.categoryFolder[category] = name }, { Text(name.ifBlank { "Racine" }) }) }
        }
        EntryList(shown, details, selection, grid, onClick = { onOpen(it, shown) }, onLongClick = { vm.toggleSelect(it.path) },
            listState = listState, gridState = gridState, showPath = true,
            header = if (shown.isEmpty()) ({ EmptyState(kindIcon(category.kind), "Rien ici pour l'instant") }) else null)
    }
}

/** Recherche dans tout le téléphone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(vm: MainViewModel, onOpen: (Entry, List<Entry>) -> Unit, showDialog: (DialogState) -> Unit, onVault: (List<File>) -> Unit) {
    val s by vm.search.collectAsState()
    val selection by vm.selection.collectAsState()
    val details by vm.details.collectAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (s.query.isEmpty()) focus.requestFocus() }
    val results = remember(s.results) { s.results.orEmpty().filter(vm::accepts) }
    // Trouvés par leur contenu : à la suite, sans répéter ceux dont le nom suffit
    val inside = remember(s.inside, results) {
        val seen = results.mapTo(HashSet()) { it.path }
        s.inside.orEmpty().filter { (e, _) -> vm.accepts(e) && e.path !in seen }
    }
    val everything = remember(results, inside) { results + inside.map { it.first } }
    val contentOn by vm.store.contentOn.collectAsState()
    val offer: (@Composable () -> Unit)? = if (contentOn || vm.pickMode != null) null else ({ OfferContentSearch { vm.push(Screen.ContentSearch) } })
    val (listState, gridState) = rememberScroll(vm, "recherche:${s.query}:${s.kind}", s.results != null)
    Column(Modifier.fillMaxSize()) {
        if (selection.isNotEmpty()) SelectionBar(vm, everything, showDialog, onVault)
        else Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") }
            TextField(s.query, { vm.setSearch(it) }, placeholder = { Text(if (contentOn) "Nom ou contenu" else "Nom de fichier ou de dossier", maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true,
                trailingIcon = { if (s.query.isNotEmpty()) IconButton(onClick = { vm.setSearch("") }) { Icon(Icons.Rounded.Close, "Effacer") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = {}),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                shape = RoundedCornerShape(28.dp), modifier = Modifier.weight(1f).focusRequester(focus))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "Tout", Kind.FOLDER to "Dossiers", Kind.IMAGE to "Images", Kind.VIDEO to "Vidéos", Kind.AUDIO to "Audio",
                Kind.DOCUMENT to "Documents", Kind.ARCHIVE to "Archives", Kind.APK to "Applis").forEach { (k, label) ->
                FilterChip(s.kind == k, { vm.setSearch(s.query, k) }, { Text(label) })
            }
        }
        if (s.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            s.results == null && inside.isEmpty() -> Column(Modifier.verticalScroll(rememberScrollState())) {
                EmptyState(Icons.Rounded.Search, "Recherche dans tout le téléphone", if (contentOn) "Tape au moins 2 lettres du nom, ou des mots écrits dans le document." else "Tape au moins 2 lettres du nom.")
                offer?.invoke()
            }
            everything.isEmpty() && !s.searching -> Column(Modifier.verticalScroll(rememberScrollState())) {
                EmptyState(Icons.Rounded.SearchOff, "Aucun résultat", "Essaie un autre mot, ou un autre filtre.")
                offer?.invoke()
            }
            else -> EntryList(results, details, selection, false, onClick = { onOpen(it, everything) }, onLongClick = { vm.toggleSelect(it.path) },
                listState = listState, gridState = gridState, showPath = true, footer = if (inside.isEmpty()) null else ({
                    item(key = "contenu") { SectionTitle("Dans le contenu") }
                    items(inside, key = { it.first.path }) { (e, text) ->
                        EntryRow(e, null, e.path in selection, selection.isNotEmpty(), true, { onOpen(e, everything) }, { vm.toggleSelect(e.path) }, excerpt = excerpt(text))
                    }
                }))
        }
    }
}
