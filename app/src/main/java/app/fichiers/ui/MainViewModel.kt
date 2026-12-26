package app.fichiers.ui

import android.app.Application
import android.os.Environment
import android.os.FileObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.fichiers.FichiersApp
import app.fichiers.data.Category
import app.fichiers.data.Duplicates
import app.fichiers.data.EmptyFolders
import app.fichiers.data.Entry
import app.fichiers.data.Fs
import app.fichiers.data.Kind
import app.fichiers.data.Kinds
import app.fichiers.data.Media
import app.fichiers.data.SortBy
import app.fichiers.data.TrashItem
import app.fichiers.data.Volume
import app.fichiers.data.Volumes
import app.fichiers.service.Op
import app.fichiers.service.Operations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** Écrans de l'appli (une pile par onglet). */
sealed interface Screen {
    data object Home : Screen
    data class Folder(val path: String) : Screen
    data class CategoryList(val category: Category) : Screen
    data object Search : Screen
    data object Clean : Screen
    data class CleanList(val kind: CleanKind) : Screen
    data object Trash : Screen
    data object Vault : Screen
    data object Settings : Screen
    data object ContentSearch : Screen
    data class TextEditor(val path: String) : Screen
    data class ImageViewer(val paths: List<String>, val index: Int) : Screen
    data class ArchiveView(val path: String) : Screen
    data class MediaPlayer(val paths: List<String>, val index: Int) : Screen
    data class Pdf(val path: String) : Screen
}

enum class Tab { BROWSE, CLEAN, VAULT }

/** Un écran plein écran (visionneuse) masque la barre des onglets. */
object Immersive {
    var on by androidx.compose.runtime.mutableStateOf(false)
    /** Sélection dans le coffre : ses actions prennent la place des onglets. */
    var selecting by androidx.compose.runtime.mutableStateOf(false)
}

/** Suggestions de nettoyage. */
enum class CleanKind(val title: String, val description: String) {
    DUPLICATES("Fichiers en double", "Le même fichier, enregistré plusieurs fois."),
    LARGE("Gros fichiers", "Les fichiers de plus de 50 Mo."),
    SCREENSHOTS("Anciennes captures d'écran", "Captures de plus de 2 mois."),
    DOWNLOADS("Anciens téléchargements", "Téléchargés il y a plus de 3 mois."),
    APKS("Applications déjà installées", "Fichiers d'installation (APK) d'applis que tu as déjà."),
    EMPTY("Dossiers vides", "Dossiers qui ne contiennent rien."),
}

/** Résultat d'une analyse de nettoyage : les fichiers, et ceux proposés à la suppression. */
data class CleanResult(val entries: List<Entry>, val suggested: Set<String>, val groups: List<List<Entry>> = emptyList()) {
    val suggestedBytes: Long get() = entries.filter { it.path in suggested }.sumOf { it.size }
}

data class FolderState(val path: String, val entries: List<Entry>?, val error: String? = null)

data class Clip(val files: List<File>, val cut: Boolean)

/** Mode « choisir un fichier pour une autre appli ». */
data class PickMode(val mime: String, val multiple: Boolean)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as FichiersApp
    val store = app.store
    val updater = app.updater
    val content = app.content

    var pickMode: PickMode? = null
    /** Appelé avec les fichiers choisis (mode sélection pour une autre appli). */
    var onPicked: ((List<File>) -> Unit)? = null

    /** En mode sélection : seuls les dossiers et les fichiers du type demandé sont montrés. */
    fun accepts(e: Entry): Boolean {
        val mode = pickMode ?: return true
        if (e.isDir || mode.mime == "*/*" || mode.mime.isBlank()) return true
        val mime = Kinds.mime(e.name)
        val (type, sub) = mode.mime.lowercase().split('/').let { it[0] to it.getOrElse(1) { "*" } }
        return mime.startsWith("$type/") && (sub == "*" || mime == "$type/$sub")
    }

    fun checkUpdate() { viewModelScope.launch { updater.check() } }
    fun installUpdate(r: app.fichiers.update.Updater.Release) { app.scope.launch { updater.downloadAndInstall(r) } }

    // ---------------------------------------------------------------- Navigation

    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()

    private val _tab = MutableStateFlow(Tab.BROWSE)
    val tab: StateFlow<Tab> = _tab.asStateFlow()

    /** Position de défilement de chaque dossier, retrouvée au retour. */
    val scrollMemory = HashMap<String, Pair<Int, Int>>()

    fun push(s: Screen) {
        clearSelection()
        stack.add(s)
    }

    /** Retour : vrai si quelque chose a été fait (sinon l'appli se ferme). */
    fun back(): Boolean {
        if (_selection.value.isNotEmpty()) { clearSelection(); return true }
        if (stack.size > 1) { (stack.removeAt(stack.lastIndex) as? Screen.TextEditor)?.let { drafts.remove(it.path) }; return true }
        if (_tab.value != Tab.BROWSE) { selectTab(Tab.BROWSE); return true }
        return false
    }

    fun selectTab(t: Tab) {
        clearSelection()
        _tab.value = t
        stack.clear()
        stack.add(when (t) { Tab.BROWSE -> Screen.Home; Tab.CLEAN -> Screen.Clean; Tab.VAULT -> Screen.Vault })
    }

    /** Ouvre un dossier ; s'il est déjà dans la pile (fil d'Ariane), on y revient. */
    fun openFolder(dir: File) {
        val i = stack.indexOfLast { it is Screen.Folder && it.path == dir.path }
        clearSelection()
        if (i >= 0) { while (stack.size > i + 1) stack.removeAt(stack.lastIndex); return }
        val top = current
        // Remonter vers un parent : on remplace plutôt que d'empiler
        if (top is Screen.Folder && Fs.isInside(File(top.path), dir) && top.path != dir.path) {
            stack.removeAt(stack.lastIndex); stack.add(Screen.Folder(dir.path)); return
        }
        stack.add(Screen.Folder(dir.path))
    }

    /** Ouvre un dossier depuis l'extérieur (raccourci) : onglet Parcourir, accueil, puis le dossier. */
    fun openFromShortcut(path: String) {
        selectTab(Tab.BROWSE)
        val f = File(path)
        if (f.isDirectory) stack.add(Screen.Folder(f.path))
    }

    // ---------------------------------------------------------------- Dossiers

    private val _folders = MutableStateFlow<Map<String, FolderState>>(emptyMap())
    val folders: StateFlow<Map<String, FolderState>> = _folders.asStateFlow()

    /** Sous-titres calculés en arrière-plan : « 12 éléments » ou taille d'un dossier. */
    private val _details = MutableStateFlow<Map<String, String>>(emptyMap())
    val details: StateFlow<Map<String, String>> = _details.asStateFlow()

    private var observer: FileObserver? = null
    private var observedPath: String? = null
    private var loadJob: Job? = null

    fun loadFolder(path: String) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val dir = File(path)
            val state = withContext(Dispatchers.IO) {
                when {
                    !dir.exists() -> FolderState(path, null, "Ce dossier n'existe plus.")
                    !dir.canRead() -> FolderState(path, null, if (path.contains("/Android/data") || path.contains("/Android/obb"))
                        "Android protège ce dossier : aucune appli de fichiers ne peut l'ouvrir." else "Impossible de lire ce dossier.")
                    else -> {
                        val files = Fs.list(dir, store.showHidden.value)
                        FolderState(path, Fs.sortEntries(files.map { Entry.of(it) }, store.sort.value) { f -> folderSizeCache[f.path] ?: 0 })
                    }
                }
            }
            _folders.value = _folders.value + (path to state)
            watch(path)
            state.entries?.let { list ->
                computeDetails(list)
                // Tri par taille : celle des dossiers n'est connue que maintenant
                if (store.folderSizes.value && store.sort.value.by == SortBy.SIZE) withContext(Dispatchers.Default) {
                    val again = Fs.sortEntries(list, store.sort.value) { f -> folderSizeCache[f.path] ?: 0 }
                    if (again != list) _folders.value = _folders.value + (path to FolderState(path, again))
                }
            }
        }
    }

    private val folderSizeCache = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private suspend fun computeDetails(entries: List<Entry>) = withContext(Dispatchers.IO) {
        val sizes = store.folderSizes.value
        val out = HashMap<String, String>()
        for (e in entries) {
            if (!isActive) return@withContext
            if (!e.isDir) continue
            val n = e.file.list()?.count { store.showHidden.value || !it.startsWith(".") } ?: 0
            val count = if (n == 0) "Vide" else "$n élément" + if (n > 1) "s" else ""
            out[e.path] = if (sizes) {
                val s = Fs.size(e.file) { !isActive }.also { folderSizeCache[e.path] = it }
                "$count · ${Fs.formatSize(s)}"
            } else count
            // Publication par paquets pour que l'écran se remplisse progressivement
            if (out.size % 40 == 0) _details.value = _details.value + out
        }
        _details.value = _details.value + out
    }

    /** Suit le dossier affiché : un téléchargement qui se termine apparaît tout seul. */
    private fun watch(path: String) {
        if (observedPath == path) return
        observer?.stopWatching()
        observedPath = path
        observer = object : FileObserver(File(path), CREATE or DELETE or MOVED_FROM or MOVED_TO or CLOSE_WRITE or ATTRIB) {
            private var pending: Job? = null
            override fun onEvent(event: Int, p: String?) {
                pending?.cancel()
                pending = viewModelScope.launch { delay(350); if (current.let { it is Screen.Folder && it.path == path }) loadFolder(path) }
            }
        }.also { it.startWatching() }
    }

    /** Appli masquée : plus de suivi du dossier, et l'analyse du stockage (lourde) attend le retour. */
    fun onHidden() {
        stopWatching()
        if (cleanJob?.isActive == true) { cleanJob?.cancel(); cleanPaused = true }
    }

    fun onVisible() { if (cleanPaused) { cleanPaused = false; analyze(force = true) } }
    private var cleanPaused = false

    /** Travail qui ne doit ni bloquer l'écran, ni s'arrêter avec lui. */
    fun background(block: () -> Unit) { app.scope.launch(Dispatchers.IO) { block() } }

    /** Texte ouvert dans l'éditeur. */
    class Draft {
        val original = androidx.compose.runtime.mutableStateOf<String?>(null)
        val text = androidx.compose.runtime.mutableStateOf("")
        val readOnly = androidx.compose.runtime.mutableStateOf<String?>(null)
        val charset = androidx.compose.runtime.mutableStateOf(Charsets.UTF_8)
    }
    val drafts = HashMap<String, Draft>()

    /** Ce qui est coché dans chaque suggestion de nettoyage. */
    val cleanChecked = HashMap<CleanKind, Pair<CleanResult, Set<String>>>()

    fun stopWatching() { observer?.stopWatching(); observer = null; observedPath = null }

    /** Tout relire (après une opération, au retour dans l'appli, réglage changé). */
    fun refreshAll() {
        (current as? Screen.Folder)?.let { loadFolder(it.path) }
        (current as? Screen.CategoryList)?.let { loadCategory(it.category) }
        if (current == Screen.Home) loadHome()
        if (current == Screen.Trash) loadTrash()
    }

    // ---------------------------------------------------------------- Sélection et presse-papiers

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()

    fun toggleSelect(path: String) {
        _selection.value = _selection.value.let { if (path in it) it - path else it + path }
    }

    fun selectAll(paths: List<String>) { _selection.value = paths.toSet() }
    fun clearSelection() { _selection.value = emptySet() }
    fun selectedFiles(): List<File> = _selection.value.map { File(it) }

    private val _clip = MutableStateFlow<Clip?>(null)
    val clip: StateFlow<Clip?> = _clip.asStateFlow()

    fun copy(cut: Boolean) {
        _clip.value = Clip(selectedFiles(), cut)
        clearSelection()
    }

    fun clearClip() { _clip.value = null }

    fun paste(dest: File) {
        val c = _clip.value ?: return
        Operations.start(app, Op.Copy(c.files, dest, c.cut))
        if (c.cut) _clip.value = null
    }

    fun delete(files: List<File>, permanently: Boolean = false) {
        clearSelection()
        Operations.start(app, Op.Delete(files, toTrash = !permanently && store.useTrash.value))
    }

    // ---------------------------------------------------------------- Accueil

    private val _volumes = MutableStateFlow<List<Volume>>(emptyList())
    val volumes: StateFlow<List<Volume>> = _volumes.asStateFlow()

    private val _recent = MutableStateFlow<List<Entry>?>(null)
    val recent: StateFlow<List<Entry>?> = _recent.asStateFlow()

    private val _categoryStats = MutableStateFlow<Map<Category, Pair<Int, Long>>>(emptyMap())
    val categoryStats: StateFlow<Map<Category, Pair<Int, Long>>> = _categoryStats.asStateFlow()

    private val _trashSize = MutableStateFlow<Pair<Int, Long>?>(null)
    val trashSize: StateFlow<Pair<Int, Long>?> = _trashSize.asStateFlow()

    private var homeJob: Job? = null

    fun loadHome() {
        homeJob?.cancel()
        homeJob = viewModelScope.launch(Dispatchers.IO) {
            delay(50) // demandé deux fois à l'ouverture : une seule lecture
            _volumes.value = Volumes.list(app)
            _recent.value = Media.recent(app, 20)
            ensureActive()
            val items = Volumes.trashItems(app)
            _trashSize.value = items.size to items.sumOf { it.size }
            _categoryStats.value = Category.entries.associateWith { Media.stats(app, it) }
        }
    }

    // ---------------------------------------------------------------- Catégories

    private val _category = MutableStateFlow<Map<Category, List<Entry>>>(emptyMap())
    val categories: StateFlow<Map<Category, List<Entry>>> = _category.asStateFlow()

    private var categoryJob: Job? = null
    /** Dossier choisi dans chaque catégorie (retrouvé au retour). */
    val categoryFolder = HashMap<Category, String>()

    fun loadCategory(c: Category) {
        categoryJob?.cancel()
        categoryJob = viewModelScope.launch(Dispatchers.IO) {
            delay(30)
            val list = Media.category(app, c) { quick ->
                // Déjà affichée : on attend la liste vérifiée, sans clignoter
                if (isActive && _category.value[c] == null) _category.value = _category.value + (c to quick)
            }
            ensureActive()
            _category.value = _category.value + (c to list)
        }
    }

    // ---------------------------------------------------------------- Recherche

    /** [inside] : trouvés par leur contenu, avec le passage (null : pas encore cherché, ou fonction éteinte). */
    data class SearchState(val query: String = "", val kind: Kind? = null, val results: List<Entry>? = null, val searching: Boolean = false,
        val inside: List<Pair<Entry, String>>? = null,
        /** Photos trouvées par ce qu'elles montrent. */
        val photos: List<Entry> = emptyList(),
        /** « Voir les … photos » : toutes montrées, aussi au retour d'une photo ouverte. */
        val allPhotos: Boolean = false)

    fun showAllPhotos() = _search.update { it.copy(allPhotos = true) }

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()
    private var searchJob: Job? = null
    private var insideJob: Job? = null
    /** Arrête aussi la requête en cours : une lettre de plus n'attend pas la fin de la précédente. */
    private var insideCancel: android.os.CancellationSignal? = null

    fun setSearch(query: String, kind: Kind? = _search.value.kind) {
        _search.update { it.copy(query = query, kind = kind, allPhotos = false) }
        searchJob?.cancel()
        insideJob?.cancel()
        insideCancel?.cancel()
        val q = query.trim()
        if (q.length < 2) { _search.update { it.copy(results = null, searching = false, inside = null, photos = emptyList()) }; return }
        searchJob = viewModelScope.launch(Dispatchers.IO) {
            delay(250) // fin de frappe
            _search.update { it.copy(searching = true) }
            fun matches(e: Entry) = kindMatches(e, kind)
            // 1. L'index d'Android : instantané
            val fromIndex = Media.searchByName(app, q).filter { it.file.exists() && matches(it) }
            val seen = fromIndex.map { it.path }.toHashSet()
            _search.update { it.copy(results = fromIndex) }
            // 2. Parcours du stockage : dossiers, fichiers cachés ou pas encore indexés
            val extra = ArrayList<Entry>()
            val needle = q.lowercase()
            val hidden = store.showHidden.value
            for (v in Volumes.list(app)) {
                val stack = ArrayDeque<File>().apply { add(v.root) }
                while (stack.isNotEmpty() && isActive && extra.size < 500) {
                    val dir = stack.removeLast()
                    for (f in dir.listFiles() ?: continue) {
                        if (f.name == Fs.TRASH_DIR || (!hidden && f.name.startsWith("."))) continue
                        if (f.isDirectory) {
                            if (f.path == "${v.root.path}/Android") continue
                            if (!Fs.isSymlink(f)) stack.add(f)
                        }
                        if (f.name.lowercase().contains(needle) && f.path !in seen) {
                            val e = Entry.of(f)
                            if (matches(e)) { extra += e; seen += f.path }
                        }
                    }
                }
                if (!isActive) return@launch
            }
            // Dossiers d'abord, puis les fichiers les plus récents
            val all = (fromIndex + extra).sortedWith(compareBy<Entry> { !it.isDir }.thenByDescending { it.modified })
            _search.update { it.copy(results = all, searching = false) }
        }
        searchInside(q, kind)
    }

    /** Dans le contenu des documents, à côté de la recherche par nom (qui n'attend jamais après). */
    private fun searchInside(q: String, kind: Kind?) {
        if (!store.contentOn.value) { _search.update { it.copy(inside = null, photos = emptyList()) }; return }
        val cancel = android.os.CancellationSignal().also { insideCancel = it }
        insideJob = viewModelScope.launch(Dispatchers.IO) {
            // Les noms d'abord : la recherche habituelle ne partage pas le disque avec celle-ci (sauf si elle s'éternise)
            withTimeoutOrNull(900) { searchJob?.join() }
            val hits = runCatching { content.search(q, cancel) }.getOrDefault(emptyList())
                .map { Entry(File(it.path), false, it.size, it.modified) to it.snippet }.filter { (e, _) -> kindMatches(e, kind) }
            ensureActive()
            _search.update { it.copy(inside = hits) }
            val photos = if (kind != null && kind != Kind.IMAGE) emptyList() else runCatching { content.photos(q, cancel) }.getOrDefault(emptyList())
                .map { Entry(File(it.path), false, it.size, it.modified) }
            ensureActive()
            _search.update { it.copy(photos = photos) }
        }
    }

    private fun kindMatches(e: Entry, kind: Kind?) = kind == null || e.kind == kind || (kind == Kind.DOCUMENT && e.kind in Kinds.DOCUMENT_KINDS)

    // ---------------------------------------------------------------- Nettoyage

    private val _clean = MutableStateFlow<Map<CleanKind, CleanResult>>(emptyMap())
    val clean: StateFlow<Map<CleanKind, CleanResult>> = _clean.asStateFlow()
    private val _cleanProgress = MutableStateFlow<Float?>(null)
    /** Progression de la recherche de doublons (null = terminée). */
    val cleanProgress: StateFlow<Float?> = _cleanProgress.asStateFlow()
    private var cleanJob: Job? = null
    private var cleanAt = 0L

    /** Taille des grandes familles de fichiers (pour la barre du stockage). */
    private val _breakdown = MutableStateFlow<Map<String, Long>>(emptyMap())
    val breakdown: StateFlow<Map<String, Long>> = _breakdown.asStateFlow()

    /** Dossiers les plus lourds du stockage interne. */
    private val _heavy = MutableStateFlow<List<Pair<File, Long>>?>(null)
    val heavy: StateFlow<List<Pair<File, Long>>?> = _heavy.asStateFlow()

    fun analyze(force: Boolean = false) {
        if (!force && cleanJob?.isActive == true) return
        if (!force && System.currentTimeMillis() - cleanAt < 3 * 60_000 && _clean.value.isNotEmpty()) return
        cleanJob?.cancel()
        cleanAt = System.currentTimeMillis()
        cleanJob = viewModelScope.launch(Dispatchers.IO) {
            _volumes.value = Volumes.list(app)
            val items = Volumes.trashItems(app)
            _trashSize.value = items.size to items.sumOf { it.size }
            _breakdown.value = linkedMapOf(
                "Images" to Media.stats(app, Category.IMAGES).second,
                "Vidéos" to Media.stats(app, Category.VIDEOS).second,
                "Audio" to Media.stats(app, Category.AUDIO).second,
                "Documents" to Media.stats(app, Category.DOCUMENTS).second,
                "Archives et APK" to Media.stats(app, Category.ARCHIVES).second + Media.stats(app, Category.APKS).second,
            )
            val now = System.currentTimeMillis()
            val day = 24 * 3600 * 1000L
            fun put(k: CleanKind, r: CleanResult) { ensureActive(); _clean.value = _clean.value + (k to r) }

            val large = Media.large(app, 50_000_000)
            put(CleanKind.LARGE, CleanResult(large, emptySet()))

            val shots = Media.query(app, "_data LIKE '%/Screenshots/%' AND date_modified < ${(now - 60 * day) / 1000}").filter { it.file.exists() }
            put(CleanKind.SCREENSHOTS, CleanResult(shots, shots.map { it.path }.toSet()))

            val dl = File(Volumes.internalRoot, Environment.DIRECTORY_DOWNLOADS)
            val oldDl = walkFiles(dl).filter { now - it.modified > 90 * day }.sortedByDescending { it.size }
            put(CleanKind.DOWNLOADS, CleanResult(oldDl, emptySet()))

            val pm = app.packageManager
            val apks = Media.category(app, Category.APKS).filter { e ->
                val info = runCatching { pm.getPackageArchiveInfo(e.path, 0) }.getOrNull() ?: return@filter false
                val installed = runCatching { pm.getPackageInfo(info.packageName, 0) }.getOrNull() ?: return@filter false
                installed.longVersionCode >= info.longVersionCode
            }
            put(CleanKind.APKS, CleanResult(apks, apks.map { it.path }.toSet()))

            val empty = EmptyFolders.find(Volumes.internalRoot) { !isActive }.map { Entry.of(it) }
            put(CleanKind.EMPTY, CleanResult(empty, empty.map { it.path }.toSet()))

            // Doublons : le plus long, en dernier
            ensureActive()
            _cleanProgress.value = 0f
            val candidates = Media.allFiles(app, 100_000).filter { it.file.exists() }
            val groups = Duplicates.find(candidates.map { it.file }, minSize = 100_000,
                onProgress = { d, t -> if (isActive) _cleanProgress.value = if (t == 0) 1f else d.toFloat() / t }, cancelled = { !isActive })
            val dupEntries = groups.map { g -> g.map { Entry.of(it) } }
            // On garde un exemplaire par groupe : de préférence dans DCIM, sinon le plus ancien
            val suggested = dupEntries.flatMap { g ->
                val keep = g.firstOrNull { "/DCIM/" in it.path } ?: g.minBy { it.modified }
                g.filter { it != keep }.map { it.path }
            }.toSet()
            put(CleanKind.DUPLICATES, CleanResult(dupEntries.flatten(), suggested, dupEntries))
            _cleanProgress.value = null

            // Dossiers les plus lourds (premier et deuxième niveau)
            _heavy.value = heavyFolders(Volumes.internalRoot).also { ensureActive() }
        }
    }

    private fun walkFiles(dir: File): List<Entry> {
        val out = ArrayList<Entry>()
        val stack = ArrayDeque<File>().apply { add(dir) }
        while (stack.isNotEmpty()) {
            for (f in stack.removeLast().listFiles() ?: continue) {
                if (Fs.isSymlink(f)) continue
                if (f.isDirectory) { if (f.name != Fs.TRASH_DIR) stack.add(f) } else out += Entry.of(f)
            }
        }
        return out
    }

    private fun heavyFolders(root: File): List<Pair<File, Long>> {
        val sizes = HashMap<String, Long>()
        val stack = ArrayDeque<File>().apply { add(root) }
        while (stack.isNotEmpty()) {
            for (f in stack.removeLast().listFiles() ?: continue) {
                if (Fs.isSymlink(f) || f.name == Fs.TRASH_DIR) continue
                if (f.isDirectory) { stack.add(f); continue }
                // On ajoute la taille aux dossiers de niveau 1 et 2 qui le contiennent
                val rel = f.path.removePrefix(root.path).trim('/').split('/')
                if (rel.size >= 2) sizes.merge(rel[0], f.length(), Long::plus)
                if (rel.size >= 3) sizes.merge(rel[0] + "/" + rel[1], f.length(), Long::plus)
            }
        }
        // Un dossier de niveau 2 n'apparaît que s'il pèse l'essentiel de son parent (sinon le parent suffit)
        return sizes.entries.filter { (k, v) -> !k.contains('/') || v > 0.5 * (sizes[k.substringBefore('/')] ?: 0) }
            .map { File(root, it.key) to it.value }
            .sortedByDescending { it.second }.distinctBy { it.first.path }.take(12)
    }

    // ---------------------------------------------------------------- Corbeille

    private val _trash = MutableStateFlow<List<TrashItem>?>(null)
    val trash: StateFlow<List<TrashItem>?> = _trash.asStateFlow()

    fun loadTrash() { viewModelScope.launch(Dispatchers.IO) { _trash.value = Volumes.trashItems(app) } }

    init {
        // Après chaque opération : on relit ce qui est affiché
        viewModelScope.launch {
            merge(Operations.changes.drop(1), store.showHidden.drop(1), store.sort.drop(1), store.folderSizes.drop(1)).collect {
                refreshAll()
                // Résultats de recherche : ce qu'on vient de supprimer ou renommer n'y reste pas
                if (Screen.Search in stack && _search.value.results != null) setSearch(_search.value.query)
                if (_clean.value.isNotEmpty()) { cleanAt = 0; if (current == Screen.Clean) analyze(force = true) }
            }
        }
    }

    override fun onCleared() {
        stopWatching()
    }
}
