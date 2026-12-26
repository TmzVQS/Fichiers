package app.fichiers.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/** Réglages et favoris, uniquement sur le téléphone. */
class Store(context: Context) {

    private val sp = context.getSharedPreferences("fichiers", Context.MODE_PRIVATE)

    private fun bool(key: String, def: Boolean) = MutableStateFlow(sp.getBoolean(key, def))

    private val _sort = MutableStateFlow(Sort(
        by = SortBy.entries.firstOrNull { it.name == sp.getString("sort_by", null) } ?: SortBy.NAME,
        descending = sp.getBoolean("sort_desc", false),
        foldersFirst = sp.getBoolean("folders_first", true),
    ))
    val sort: StateFlow<Sort> = _sort.asStateFlow()
    fun setSort(s: Sort) {
        sp.edit { putString("sort_by", s.by.name); putBoolean("sort_desc", s.descending); putBoolean("folders_first", s.foldersFirst) }
        _sort.value = s
    }

    private val _grid = bool("grid", false)
    /** Affichage en grille (sinon en liste). */
    val grid: StateFlow<Boolean> = _grid.asStateFlow()
    fun setGrid(on: Boolean) { sp.edit { putBoolean("grid", on) }; _grid.value = on }

    private val _theme = MutableStateFlow(sp.getString("theme", null) ?: "auto")
    /** Apparence : « auto » (suit le téléphone), « light » ou « dark ». */
    val theme: StateFlow<String> = _theme.asStateFlow()
    fun setTheme(t: String) { sp.edit { putString("theme", t) }; _theme.value = t }

    private val _showHidden = bool("show_hidden", false)
    val showHidden: StateFlow<Boolean> = _showHidden.asStateFlow()
    fun setShowHidden(on: Boolean) { sp.edit { putBoolean("show_hidden", on) }; _showHidden.value = on }

    private val _useTrash = bool("use_trash", true)
    /** Supprimer = mettre à la corbeille (30 jours), sinon supprimer définitivement. */
    val useTrash: StateFlow<Boolean> = _useTrash.asStateFlow()
    fun setUseTrash(on: Boolean) { sp.edit { putBoolean("use_trash", on) }; _useTrash.value = on }

    private val _folderSizes = bool("folder_sizes", false)
    /** Calculer la taille des dossiers dans les listes (plus lent sur les gros dossiers). */
    val folderSizes: StateFlow<Boolean> = _folderSizes.asStateFlow()
    fun setFolderSizes(on: Boolean) { sp.edit { putBoolean("folder_sizes", on) }; _folderSizes.value = on }

    private val _autoUpdate = bool("auto_update", true)
    val autoCheckUpdates: StateFlow<Boolean> = _autoUpdate.asStateFlow()
    fun setAutoCheckUpdates(on: Boolean) { sp.edit { putBoolean("auto_update", on) }; _autoUpdate.value = on }

    // ---------------------------------------------------------------- Recherche dans le contenu

    private val _contentOn = bool("content_on", false)
    /** Chercher aussi dans le contenu des documents (éteint au départ). */
    val contentOn: StateFlow<Boolean> = _contentOn.asStateFlow()
    fun setContentOn(on: Boolean) { sp.edit { putBoolean("content_on", on) }; _contentOn.value = on }

    private val _contentPaused = bool("content_paused", false)
    val contentPaused: StateFlow<Boolean> = _contentPaused.asStateFlow()
    fun setContentPaused(on: Boolean) { sp.edit { putBoolean("content_paused", on) }; _contentPaused.value = on }

    private val _contentBackground = bool("content_background", true)
    /** L'analyse continue quand on quitte l'appli, avec une notification qui montre où elle en est. */
    val contentBackground: StateFlow<Boolean> = _contentBackground.asStateFlow()
    fun setContentBackground(on: Boolean) { sp.edit { putBoolean("content_background", on) }; _contentBackground.value = on }

    private val _contentPhotos = bool("content_photos", false)
    /** Retrouver aussi les photos par ce qu'elles montrent (demande un téléchargement, une fois). */
    val contentPhotos: StateFlow<Boolean> = _contentPhotos.asStateFlow()
    fun setContentPhotos(on: Boolean) { sp.edit { putBoolean("content_photos", on) }; _contentPhotos.value = on }

    /** Il reste des fichiers à lire (vrai tant que la première analyse n'est pas allée au bout). */
    var contentUnfinished: Boolean
        get() = sp.getBoolean("content_unfinished", true)
        set(v) { if (v != contentUnfinished) sp.edit { putBoolean("content_unfinished", v) } }

    /** « Arrêter » touché dans la notification : gardé même si l'appli est relancée par Android, jusqu'à la prochaine ouverture. */
    var contentHalted: Boolean
        get() = sp.getBoolean("content_halted", false)
        set(v) { if (v != contentHalted) sp.edit { putBoolean("content_halted", v) } }

    private val _contentFolders = MutableStateFlow(if (sp.contains("content_folders")) readList("content_folders")
        else listOf("Documents", "Download", "DCIM", "Pictures").map { java.io.File(Volumes.internalRoot, it).path })
    /** Dossiers analysés (chemins). */
    val contentFolders: StateFlow<List<String>> = _contentFolders.asStateFlow()
    fun setContentFolders(list: List<String>) { writeList("content_folders", list); _contentFolders.value = list }

    // ---------------------------------------------------------------- Favoris et dossiers récents

    private fun readList(key: String): List<String> = runCatching {
        val a = JSONArray(sp.getString(key, "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    private fun writeList(key: String, list: List<String>) = sp.edit { putString(key, JSONArray(list).toString()) }

    private val _favorites = MutableStateFlow(readList("favorites"))
    /** Dossiers et fichiers favoris (chemins). */
    val favorites: StateFlow<List<String>> = _favorites.asStateFlow()

    fun toggleFavorite(path: String) {
        val list = _favorites.value.let { if (path in it) it - path else it + path }
        writeList("favorites", list); _favorites.value = list
    }

    fun replaceFavoritePath(old: String, new: String) {
        if (_favorites.value.none { it == old || it.startsWith("$old/") }) return
        val list = _favorites.value.map { if (it == old) new else if (it.startsWith("$old/")) new + it.removePrefix(old) else it }
        writeList("favorites", list); _favorites.value = list
    }

    var askedNotifications: Boolean
        get() = sp.getBoolean("asked_notifications", false)
        set(v) = sp.edit { putBoolean("asked_notifications", v) }
}
