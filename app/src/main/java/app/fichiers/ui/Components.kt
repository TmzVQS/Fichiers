package app.fichiers.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fichiers.data.Entry
import app.fichiers.data.Fs
import app.fichiers.data.Kind
import java.util.Locale

// Préparés une fois (une liste en formate des centaines en défilant)
private val HOUR = java.time.format.DateTimeFormatter.ofPattern("HH:mm", Locale.FRENCH)
private val DAY = java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
private val DAY_YEAR = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRENCH)

/** « Aujourd'hui 14:02 », « Hier 09:15 », « 3 mars », « 3 mars 2024 ». */
fun formatDate(ms: Long): String {
    if (ms <= 0) return ""
    val t = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
    val today = java.time.LocalDate.now()
    return when {
        t.toLocalDate() == today -> "Aujourd'hui " + HOUR.format(t)
        t.toLocalDate() == today.minusDays(1) -> "Hier " + HOUR.format(t)
        t.year == today.year -> DAY.format(t)
        else -> DAY_YEAR.format(t)
    }
}

fun subtitle(e: Entry, detail: String?): String =
    if (e.isDir) listOfNotNull(detail, formatDate(e.modified).ifBlank { null }).joinToString(" · ")
    else "${formatDate(e.modified)} · ${Fs.formatSize(e.size)}"

/**
 * Liste ou grille de fichiers, avec sélection. [showPath] : afficher le dossier de chaque élément
 * (recherche, catégories). [header] : contenu au-dessus (en pleine largeur).
 */
@Composable
fun EntryList(
    entries: List<Entry>,
    details: Map<String, String>,
    selection: Set<String>,
    grid: Boolean,
    onClick: (Entry) -> Unit,
    onLongClick: (Entry) -> Unit,
    listState: LazyListState,
    gridState: LazyGridState,
    modifier: Modifier = Modifier,
    showPath: Boolean = false,
    bottomPadding: Dp = LocalBottomPad.current + 80.dp,
    header: (@Composable () -> Unit)? = null,
    /** Suite de la liste (pas en grille). */
    footer: (LazyListScope.() -> Unit)? = null,
) {
    if (grid) {
        LazyVerticalGrid(GridCells.Adaptive(108.dp), modifier.fillMaxSize(), gridState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
            items(entries, key = { it.path }) { e ->
                GridCell(e, e.path in selection, selection.isNotEmpty(), { onClick(e) }, { onLongClick(e) })
            }
        }
    } else {
        LazyColumn(modifier.fillMaxSize(), listState, contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding)) {
            if (header != null) item { header() }
            itemsIndexed(entries, key = { _, e -> e.path }) { i, e ->
                EntryRow(e, details[e.path], e.path in selection, selection.isNotEmpty(), showPath, { onClick(e) }, { onLongClick(e) }, first = i == 0, last = i == entries.lastIndex)
            }
            footer?.invoke(this)
        }
    }
}

/** Fond d'un élément choisi. */
@Composable
internal fun selectedColor(selected: Boolean) = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest

/** Ligne d'un fichier ou d'un dossier, dans une carte ([first] et [last] : coins arrondis). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EntryRow(
    e: Entry,
    detail: String?,
    selected: Boolean,
    selecting: Boolean,
    showPath: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** Passage trouvé dans le document. */
    excerpt: AnnotatedString? = null,
    first: Boolean = false,
    last: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.groupPart(first, last, 72.dp, color = selectedColor(selected))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = 62.dp).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            FileThumb(e.file, e.isDir, 42.dp, date = e.modified)
            if (e.kind == Kind.VIDEO) Icon(Icons.Rounded.PlayCircle, null, tint = Color.White,
                modifier = Modifier.align(Alignment.Center).size(18.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, color = c.onSurface, fontSize = 17.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (excerpt != null) Text(excerpt, color = c.onSurface, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 2.dp))
            Text(if (showPath) (e.file.parentFile?.name ?: "") + " · " + subtitle(e, detail) else subtitle(e, detail),
                color = c.onSurfaceVariant, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selecting) { Spacer(Modifier.width(10.dp)); SelectMark(selected) } else if (e.isDir) { Spacer(Modifier.width(4.dp)); Chevron() }
    }
}

/** Rond à cocher d'un élément, pendant une sélection. */
@Composable
internal fun SelectMark(on: Boolean, modifier: Modifier = Modifier, onPhoto: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Box(modifier.size(25.dp).then(if (on) Modifier.background(c.primary, CircleShape).border(1.5.dp, if (onPhoto) Color.White else c.primary, CircleShape)
        else Modifier.background(if (onPhoto) Color(0x59000000) else Color.Transparent, CircleShape).border(1.7.dp, if (onPhoto) Color.White else c.outline, CircleShape)), contentAlignment = Alignment.Center) {
        if (on) Icon(Icons.Rounded.Check, "Sélectionné", Modifier.size(17.dp), tint = c.onPrimary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GridCell(e: Entry, selected: Boolean, selecting: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.clip(RoundedCornerShape(20.dp))
            .background(selectedColor(selected))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            if (e.isDir) KindBadge(Kind.FOLDER, 64.dp) else FileThumb(e.file, false, 96.dp, if (e.kind in FULL_THUMBS) Modifier.fillMaxSize() else Modifier, corner = 15.dp, date = e.modified)
            if (e.kind == Kind.VIDEO) Icon(Icons.Rounded.PlayCircle, null, tint = Color.White, modifier = Modifier.size(30.dp))
            if (selecting) SelectMark(selected, Modifier.align(Alignment.TopEnd).padding(5.dp), onPhoto = true)
        }
        Text(e.name, color = c.onSurface, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.MiddleEllipsis,
            textAlign = TextAlign.Center, lineHeight = 16.sp, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp, start = 2.dp, end = 2.dp))
    }
}

/** Types dont la vignette remplit toute la case. */
private val FULL_THUMBS = setOf(Kind.IMAGE, Kind.VIDEO)

/** Message centré pour une liste vide. */
@Composable
fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String? = null) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBadge(icon, Color(0xFF858C99), 72.dp)
        Spacer(Modifier.height(18.dp))
        Text(title, color = c.onSurface, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (text != null) Text(text, color = c.onSurfaceVariant, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}
