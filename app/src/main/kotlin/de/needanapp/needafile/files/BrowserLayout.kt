package de.needanapp.needafile.files

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HorizontalSplit
import androidx.compose.material.icons.outlined.TableRows
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.needanapp.design.theme.LocalDesignColors
import de.needanapp.needafile.R
import de.needanapp.needafile.core.FileEntry
import de.needanapp.needafile.core.Sorting
import de.needanapp.needafile.core.getMimeType
import java.util.Locale

/** The ways the files page can be laid out, chosen in the settings; the table unless chosen otherwise. */
enum class BrowserLayout(val id: Int, @StringRes val label: Int, val icon: ImageVector) {
    /** The classic list, details, grid or gallery of the folder options. */
    STANDARD(0, R.string.layout_standard, Icons.Outlined.ViewAgenda),

    /** The folder as a tree: folders open in place, a tapped file shows its info card. */
    OUTLINE(1, R.string.layout_outline, Icons.Outlined.AccountTree),

    /** Two folders above each other, copied and moved between. */
    DUAL(2, R.string.layout_dual, Icons.Outlined.HorizontalSplit),

    /** Fixed columns for name, size and date, each file a sheet in the color of its kind. */
    TABLE(3, R.string.layout_table, Icons.Outlined.TableRows),
    ;

    companion object {
        /** [TABLE]'s id, the layout of a new installation and of everyone who never chose one. */
        const val DEFAULT_ID = 3

        fun of(id: Int) = entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

// region kinds of files

private val TYPE_DOCUMENTS = setOf("doc", "docx", "odt", "rtf", "epub", "pages")
private val TYPE_SPREADSHEETS = setOf("xls", "xlsx", "ods", "csv", "tsv", "numbers")
private val TYPE_PRESENTATIONS = setOf("ppt", "pptx", "odp", "key")
private val TYPE_ARCHIVES = setOf("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz", "zst", "jar")
private val TYPE_CODE = setOf("kt", "java", "js", "ts", "py", "c", "cpp", "h", "sh", "json", "xml", "html", "css", "yml", "yaml", "gradle", "kts")
private val TYPE_PACKAGES = setOf("apk", "apks", "xapk", "aab")

/** The color of a kind of file, the same in every layout: red PDFs, blue documents, green spreadsheets and so on. */
fun typeColor(name: String): Color {
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when {
        extension == "pdf" -> Color(0xFFC5221F)
        extension in TYPE_PACKAGES -> Color(0xFF2E9E5B)
        extension in TYPE_DOCUMENTS -> Color(0xFF1A62D6)
        extension in TYPE_SPREADSHEETS -> Color(0xFF188038)
        extension in TYPE_PRESENTATIONS -> Color(0xFFC98500)
        extension in TYPE_ARCHIVES -> Color(0xFF795548)
        extension in TYPE_CODE -> Color(0xFF3949AB)
        else -> when (name.getMimeType().substringBefore('/')) {
            "image" -> Color(0xFF00897B)
            "video" -> Color(0xFFC2185B)
            "audio" -> Color(0xFF7B1FA2)
            "text" -> Color(0xFF546E7A)
            else -> Color(0xFF607D8B)
        }
    }
}

/**
 * [typeColor] as the color world shows it on badges and bands: as it is, or muted in a calm world, so only the accent
 * stands out there.
 */
@Composable
fun shownTypeColor(name: String): Color = LocalDesignColors.current.symbolColor(typeColor(name))

/**
 * [typeColor] as a symbol color: lighter on dark backgrounds, so it stays readable there; a calm color world mutes it
 * to a tone that reads in its theme.
 */
@Composable
fun typeTint(name: String): Color {
    val design = LocalDesignColors.current
    if (design.quietSymbols) return design.symbolColor(typeColor(name))
    val color = typeColor(name)
    return if (MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE) lerp(color, Color.White, DARK_LIGHTENING) else color
}

/** The color of folder symbols: the accent, muted like the file types in a calm color world. */
@Composable
fun folderColor(): Color = LocalDesignColors.current.symbolColor(MaterialTheme.colorScheme.primary)

/** The extension as the badge shows it, at most four letters; empty for a file without one. */
fun typeTag(name: String): String {
    val extension = name.substringAfterLast('.', "")
    if (extension.isEmpty() || extension.length == name.length || extension.length > MAX_TAG * 2) return ""
    return extension.take(MAX_TAG).uppercase(Locale.getDefault())
}

/**
 * The kind of a file at a glance: its extension on a badge in the color of its kind. Folders show the folder symbol in
 * the accent color; a marked entry a check mark on the badge.
 */
@Composable
fun TypeBadge(item: FileEntry, marked: Boolean, modifier: Modifier = Modifier, isOpenFolder: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(7.dp)
    Box(modifier.size(BADGE_WIDTH, BADGE_HEIGHT), contentAlignment = Alignment.Center) {
        when {
            marked -> Box(Modifier.size(BADGE_WIDTH, BADGE_HEIGHT).clip(shape).background(colors.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(18.dp))
            }

            item.isDirectory -> Icon(
                if (isOpenFolder) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                contentDescription = null,
                tint = folderColor(),
                modifier = Modifier.size(26.dp),
            )

            else -> {
                val appIcon = rememberAppIcon(item, BADGE_APP_ICON)
                if (appIcon != null) {
                    AppIconWithTag(appIcon, item.name, BADGE_APP_ICON, Modifier.size(BADGE_WIDTH, BADGE_HEIGHT).padding(start = 3.dp, top = 1.dp))
                } else {
                    val color = shownTypeColor(item.name)
                    val tag = typeTag(item.name)
                    // dark letters on the light colors, white ones on the dark: whichever stands out more
                    val text = if (color.luminance() > BADGE_TEXT_SWITCH) Color.Black else Color.White
                    Box(Modifier.size(BADGE_WIDTH, BADGE_HEIGHT).clip(shape).background(color), contentAlignment = Alignment.Center) {
                        if (tag.isEmpty()) {
                            Icon(typeIcon(item.name), contentDescription = null, tint = text, modifier = Modifier.size(16.dp))
                        } else {
                            Text(tag, color = text, fontSize = if (tag.length > 3) 9.sp else 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, letterSpacing = 0.sp)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The icon of the app in an APK file with the extension on a small tag at its lower right, so it still reads as a file
 * of that kind. A narrow gap is cut out around the tag, so it stands apart from the icon on any background.
 */
@Composable
internal fun AppIconWithTag(icon: ImageBitmap, name: String, iconSize: Dp, modifier: Modifier = Modifier) {
    val tag = typeTag(name)
    val color = shownTypeColor(name)
    val text = if (color.luminance() > BADGE_TEXT_SWITCH) Color.Black else Color.White
    // part of the symbol, so it keeps its size at any font size
    val letters = with(LocalDensity.current) { APP_TAG_LETTERS.toSp() }
    Box(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        Image(icon, contentDescription = null, modifier = Modifier.size(iconSize))
        if (tag.isNotEmpty()) {
            Text(
                tag,
                color = text,
                fontSize = letters,
                lineHeight = letters,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .drawBehind {
                        val gap = APP_TAG_GAP.toPx()
                        drawRoundRect(
                            Color.Black,
                            topLeft = Offset(-gap, -gap),
                            size = Size(size.width + 2 * gap, size.height + 2 * gap),
                            cornerRadius = CornerRadius(APP_TAG_CORNER.toPx() + gap),
                            blendMode = BlendMode.Clear,
                        )
                    }
                    .background(color, RoundedCornerShape(APP_TAG_CORNER))
                    .padding(horizontal = 3.dp, vertical = 1.dp),
            )
        }
    }
}

private val BADGE_WIDTH = 36.dp
private val BADGE_HEIGHT = 26.dp
private val BADGE_APP_ICON = 24.dp
private val APP_TAG_LETTERS = 7.5.dp
private val APP_TAG_GAP = 1.5.dp
private val APP_TAG_CORNER = 3.dp
private const val MAX_TAG = 4
private const val DARK_SURFACE = 0.5f
private const val DARK_LIGHTENING = 0.35f

/** Above this luminance black letters contrast more with a badge than white ones. */
private const val BADGE_TEXT_SWITCH = 0.179f

// endregion

/**
 * A name that may wrap after an underscore, a hyphen or a dot too, not only at spaces, so a long file name breaks where
 * it reads well; without hyphenation Android never breaks after a hyphen and would cut such a name anywhere. Never
 * before the extension, which stays with the last part of the name, and never right before a hyphen, so no line starts
 * with one. It is never shortened and gets no hyphens.
 */
fun breakableName(name: String): String {
    val extensionDot = name.lastIndexOf('.')
    return buildString(name.length + 8) {
        name.forEachIndexed { index, char ->
            append(char)
            val breaksAfter = char == '_' || char == '-' || char == '.' && index != extensionDot
            if (breaksAfter && index in 1 until name.lastIndex && name[index + 1] != '-') append(ZERO_WIDTH_SPACE)
        }
    }
}

private const val ZERO_WIDTH_SPACE = '\u200B'

/** A column title that sorts by [kind]; the active one is in the accent color with the direction as an arrow. */
@Composable
fun SortTitle(@StringRes label: Int, kind: Int, sorting: Int, onSort: (Int) -> Unit, modifier: Modifier = Modifier, alignEnd: Boolean = false) {
    val isActive = sorting and kind != 0
    val isDescending = sorting and Sorting.DESCENDING != 0
    val color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = stringResource(R.string.sort_by)) { onSort(kind) }
            .heightIn(min = 40.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1, textAlign = if (alignEnd) TextAlign.End else TextAlign.Start)
        if (isActive) {
            Icon(
                if (isDescending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                contentDescription = stringResource(if (isDescending) R.string.descending else R.string.ascending),
                tint = color,
                modifier = Modifier.padding(start = 2.dp).size(14.dp),
            )
        }
    }
}
