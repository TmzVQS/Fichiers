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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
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
fun HomeScreen(vm: MainViewModel, onOpen: (Entry, List<Entry>) -> Unit) {
    val c = MaterialTheme.colorScheme
    val volumes by vm.volumes.collectAsState()
    val recent by vm.recent.collectAsState()
    val stats by vm.categoryStats.collectAsState()
    val favorites by vm.store.favorites.collectAsState()
    val trash by vm.trashSize.collectAsState()
    LaunchedEffect(Unit) { vm.loadHome() }
    TitledList("Fichiers") {
        item {
            ScreenTitle("Fichiers") { IconButton(onClick = { vm.push(Screen.Settings) }) { Icon(Icons.Rounded.Settings, "Réglages") } }
            // Champ de recherche : ouvre l'écran de recherche
            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(SearchShape).background(c.surfaceContainerHigh)
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { vm.push(Screen.Search) }.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = c.onSurfaceVariant)
                Spacer(Modifier.width(9.dp))
                Text("Rechercher dans le téléphone", color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Category.entries.chunked(2).forEach { row ->
                    // La dernière, seule sur sa ligne : toute la largeur
                    if (row.size == 1) row.first().let { cat ->
                        SoftCard(onClick = { vm.push(Screen.CategoryList(cat)) }, padding = 14.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                KindBadge(cat.kind, 36.dp); Spacer(Modifier.width(12.dp))
                                Text(cat.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                Text(categorySize(stats[cat]), color = c.onSurfaceVariant); Spacer(Modifier.width(4.dp)); Chevron()
                            }
                        }
                    } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { cat ->
                            SoftCard(Modifier.weight(1f), onClick = { vm.push(Screen.CategoryList(cat)) }, padding = 14.dp) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    KindBadge(cat.kind, 36.dp)
                                    Box(Modifier.weight(1f).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
                                        OneLine(categorySize(stats[cat]), androidx.compose.ui.text.TextStyle(fontWeight = FontWeight.Bold), 18.sp)
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                // Rapetisse avec un gros texte au lieu d'être coupé
                                OneLine(cat.label, androidx.compose.ui.text.TextStyle(fontWeight = FontWeight.SemiBold, color = c.onSurfaceVariant), 16.sp)
                            }
                        }
                    }
                }
            }
        }
        item {
            SectionLabel("Stockage")
            MenuCard(Modifier.padding(horizontal = 16.dp)) {
                volumes.forEach { v ->
                    Row(Modifier.fillMaxWidth().clickable { vm.openFolder(v.root) }.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(if (v.primary) Icons.Rounded.PhoneAndroid else if (v.removable && v.name.contains("USB", true)) Icons.Rounded.Usb else Icons.Rounded.SdCard, Color(0xFF3557D6))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(v.name)
                            LinearProgressIndicator({ if (v.total > 0) v.used.toFloat() / v.total else 0f }, Modifier.padding(vertical = 7.dp))
                            Text("${Fs.formatSize(v.free)} libres sur ${Fs.formatSize(v.total)}", fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp)); Chevron()
                    }
                }
            }
        }
        if (favorites.isNotEmpty()) item {
            SectionLabel("Favoris")
            MenuCard(Modifier.padding(horizontal = 16.dp), inset = 70.dp) {
                favorites.forEach { path ->
                    val f = File(path)
                    Row(Modifier.fillMaxWidth().clickable {
                        if (f.isDirectory) vm.openFolder(f) else if (f.exists()) onOpen(Entry.of(f), listOf(Entry.of(f)))
                    }.heightIn(min = 58.dp).padding(start = 16.dp, end = 12.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box { FileThumb(f, f.isDirectory, 40.dp); Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFC21A), modifier = Modifier.align(Alignment.BottomEnd).size(15.dp)) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, color = if (f.exists()) c.onSurface else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (f.exists()) Volumes.pretty(LocalContext.current, f.parentFile ?: f) else "Introuvable", fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!f.exists()) SoftClose("Retirer") { vm.store.toggleFavorite(path) } else Chevron()
                    }
                }
            }
        }
        val rec = recent
        if (!rec.isNullOrEmpty()) item {
            SectionLabel("Récents")
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(rec, key = { it.path }) { e ->
                    Column(Modifier.width(112.dp).clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerLowest).clickable { onOpen(e, rec) }.padding(6.dp)) {
                        Box(Modifier.size(100.dp), contentAlignment = Alignment.Center) { FileThumb(e.file, false, if (e.kind == Kind.IMAGE || e.kind == Kind.VIDEO) 100.dp else 64.dp, corner = 15.dp, date = e.modified) }
                        Text(e.name, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, color = c.onSurface, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp))
                        Text(formatDate(e.modified), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp))
                    }
                }
            }
        }
        item {
            SectionLabel("Autres")
            MenuCard(Modifier.padding(horizontal = 16.dp)) {
                MenuRow(Icons.Rounded.Delete, Color(0xFF7C7C82), "Corbeille",
                    trash?.let { if (it.first == 0) "Vide" else "${it.first} élément${if (it.first > 1) "s" else ""} · ${Fs.formatSize(it.second)}" } ?: "…") { vm.push(Screen.Trash) }
            }
        }
    }
}

private fun categorySize(s: Pair<Int, Long>?) = if (s == null) "…" else Fs.formatSize(s.second)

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
    Selectable(vm, entries, showDialog) {
        if (selection.isNotEmpty()) SelectionBar(vm, entries, showDialog, onVault)
        else TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            title = { Text(if (volume != null && volume.root.path == path) volume.name else dir.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            actions = {
                IconButton(onClick = { vm.push(Screen.Search) }) { Icon(Icons.Rounded.Search, "Rechercher") }
                MoreMenu(listOf(
                    MenuItem("Nouveau dossier", Icons.Rounded.CreateNewFolder) { showDialog(DialogState.NewFolder(dir)) },
                    MenuItem("Nouveau fichier texte", Icons.AutoMirrored.Rounded.NoteAdd) { showDialog(DialogState.NewFile(dir)) },
                    MenuItem("Tout sélectionner", Icons.Rounded.DoneAll) { vm.selectAll(entries.map { it.path }) },
                    MenuItem(if (hidden) "Masquer les fichiers cachés" else "Afficher les fichiers cachés", if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility) { vm.store.setShowHidden(!hidden) },
                    MenuItem(if (path in favorites) "Retirer des favoris" else "Ajouter aux favoris", if (path in favorites) Icons.Rounded.Star else Icons.Rounded.StarBorder) { vm.store.toggleFavorite(path) },
                    MenuItem("Raccourci sur l'écran d'accueil", Icons.Rounded.AddToHomeScreen) { app.fichiers.Opener.pinFolder(context, dir) },
                    MenuItem("Propriétés", Icons.Rounded.Info) { showDialog(DialogState.Properties(listOf(dir))) },
                ), "Plus")
            },
        )
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Breadcrumbs(vm, dir, Modifier.weight(1f))
            IconButton(onClick = { showDialog(DialogState.Sort) }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Trier", tint = c.primary) }
            IconButton(onClick = { vm.store.setGrid(!grid) }) { Icon(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, if (grid) "Liste" else "Grille", tint = c.primary) }
        }
        when {
            state == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            state.error != null -> EmptyState(Icons.Rounded.FolderOff, state.error)
            else -> EntryList(entries, details, selection, grid,
                onClick = { e -> onOpen(e, entries) }, onLongClick = { e -> vm.toggleSelect(e.path) },
                listState = listState, gridState = gridState,
                header = if (entries.isEmpty()) ({ EmptyState(Icons.Rounded.CreateNewFolder, "Dossier vide", "Utilise ••• › Nouveau dossier, ou colle des fichiers ici.") }) else null)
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
private fun Breadcrumbs(vm: MainViewModel, dir: File, modifier: Modifier = Modifier) {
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
    Row(modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { i, f ->
            val last = i == steps.lastIndex
            Text(if (i == 0 && volume != null) volume.name else f.name, fontSize = 14.sp, lineHeight = 18.sp,
                color = if (last) c.primary else c.onSurfaceVariant, fontWeight = if (last) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !last) { vm.openFolder(f) }.padding(horizontal = 6.dp, vertical = 13.dp))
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
    Selectable(vm, shown, showDialog) {
        if (selection.isNotEmpty()) SelectionBar(vm, shown, showDialog, onVault)
        else TopAppBar(
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } },
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(category.label)
                    if (entries != null) Text("${shown.size} fichier${if (shown.size > 1) "s" else ""}", fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
        if (entries == null) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp)); return@Selectable }
        if (folders.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
    LaunchedEffect(Unit) { if (s.query.isEmpty()) runCatching { focus.requestFocus() } }
    val results = remember(s.results) { s.results.orEmpty().filter(vm::accepts) }
    // Trouvés par leur contenu : à la suite, sans répéter ceux dont le nom suffit
    val inside = remember(s.inside, results) {
        val seen = results.mapTo(HashSet()) { it.path }
        s.inside.orEmpty().filter { (e, _) -> vm.accepts(e) && e.path !in seen }
    }
    // Par ce qu'elles montrent : sans répéter celles déjà trouvées par leur nom ou leur texte
    val photos = remember(s.photos, inside, results) {
        val seen = results.mapTo(HashSet()) { it.path }.apply { inside.forEach { add(it.first.path) } }
        s.photos.filter { vm.accepts(it) && it.path !in seen }
    }
    val perRow = ((androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 22) / 118).coerceAtLeast(3)
    val shownPhotos = if (s.allPhotos || s.kind == Kind.IMAGE || photos.size <= 2 * perRow) photos else photos.take(2 * perRow)
    val everything = remember(results, inside, photos) { results + photos + inside.map { it.first } }
    val photosOn by vm.store.contentPhotos.collectAsState()
    val contentOn by vm.store.contentOn.collectAsState()
    val offer: (@Composable () -> Unit)? = if (vm.pickMode != null || (contentOn && (photosOn || !vm.content.photosSupported))) null
        else if (contentOn) ({ OfferContentSearch(true) { vm.push(Screen.ContentSearch) } })
        else ({ OfferContentSearch(false) { vm.push(Screen.ContentSearch) } })
    val (listState, gridState) = rememberScroll(vm, "recherche:${s.query}:${s.kind}", s.results != null)
    Selectable(vm, everything, showDialog) {
        if (selection.isNotEmpty()) SelectionBar(vm, everything, showDialog, onVault)
        else Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CompositionLocalProvider(LocalInBar provides true) { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") } }
            OutlinedTextField(s.query, { vm.setSearch(it) }, placeholder = { Text(if (contentOn) "Nom ou contenu" else "Nom de fichier ou de dossier", maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = if (s.query.isNotEmpty()) ({ SoftClose("Effacer") { vm.setSearch("") } }) else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = {}),
                shape = SearchShape, modifier = Modifier.weight(1f).focusRequester(focus))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "Tout", Kind.FOLDER to "Dossiers", Kind.IMAGE to "Images", Kind.VIDEO to "Vidéos", Kind.AUDIO to "Audio",
                Kind.DOCUMENT to "Documents", Kind.ARCHIVE to "Archives", Kind.APK to "Applis").forEach { (k, label) ->
                FilterChip(s.kind == k, { vm.setSearch(s.query, k) }, { Text(label) })
            }
        }
        if (s.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        when {
            s.results == null && inside.isEmpty() && photos.isEmpty() -> Column(Modifier.verticalScroll(rememberScrollState())) {
                EmptyState(Icons.Rounded.Search, "Recherche dans tout le téléphone", if (contentOn && photosOn) "Tape un nom, des mots écrits dans le document, ou ce que montre la photo : « plage », « chien »…"
                    else if (contentOn) "Tape au moins 2 lettres du nom, ou des mots écrits dans le document." else "Tape au moins 2 lettres du nom.")
                offer?.invoke()
            }
            everything.isEmpty() && !s.searching -> Column(Modifier.verticalScroll(rememberScrollState())) {
                EmptyState(Icons.Rounded.SearchOff, "Aucun résultat", "Essaie un autre mot, ou un autre filtre.")
                offer?.invoke()
            }
            else -> EntryList(results, details, selection, false, onClick = { onOpen(it, everything) }, onLongClick = { vm.toggleSelect(it.path) },
                listState = listState, gridState = gridState, showPath = true, footer = if (inside.isEmpty() && photos.isEmpty()) null else ({
                    if (photos.isNotEmpty()) item(key = "photos") { SectionLabel("Sur les photos") }
                    itemsIndexed(shownPhotos.chunked(perRow), key = { _, row -> "photo:" + row.first().path }) { _, row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { e -> Box(Modifier.weight(1f)) { GridCell(e, e.path in selection, selection.isNotEmpty(), { onOpen(e, everything) }, { vm.toggleSelect(e.path) }) } }
                            repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (shownPhotos.size < photos.size) item(key = "toutes") {
                        OutlinedButton(onClick = { vm.showAllPhotos() }, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()) { Text("Voir les ${photos.size} photos") }
                    }
                    if (inside.isNotEmpty()) item(key = "contenu") { SectionLabel("Dans le contenu") }
                    itemsIndexed(inside, key = { _, it -> it.first.path }) { i, (e, text) ->
                        EntryRow(e, null, e.path in selection, selection.isNotEmpty(), true, { onOpen(e, everything) }, { vm.toggleSelect(e.path) }, excerpt = excerpt(text), first = i == 0, last = i == inside.lastIndex)
                    }
                }))
        }
    }
}
