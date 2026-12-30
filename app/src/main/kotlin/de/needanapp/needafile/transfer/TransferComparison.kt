package de.needanapp.needafile.transfer

import android.content.Context
import de.needanapp.needafile.R
import de.needanapp.needafile.core.FileEntry
import de.needanapp.needafile.errors.LocalizedException
import de.needanapp.needafile.files.getVirtualInnerPath
import de.needanapp.needafile.files.isVirtualPath
import de.needanapp.needafile.remote.BrowserFile
import de.needanapp.needafile.remote.TransferCancelledException
import de.needanapp.needafile.remote.joinRemotePath
import java.io.File

/** What happens to items that already exist where they are copied. */
enum class ConflictChoice {
    /** Files of the same size stay as they are, all others are copied; folders are merged. */
    DIFFERENT_SIZE,
    OVERWRITE,

    /** What exists there is left out, folders with all their content. */
    SKIP,
}

/**
 * The files a copy leaves out, by their paths at the source (on a server, in an archive or vault the path in there).
 * A move leaves them where they are.
 */
class SkippedFiles(private val paths: Set<String>) {
    private val folders = HashSet<String>().apply {
        paths.forEach { path ->
            var parent = folderOf(path)
            // the folders above are in already once one of them is
            while (parent.isNotEmpty() && add(parent)) parent = folderOf(parent)
        }
    }

    /** Paths on the phone may use another separator where the tests run. */
    private fun folderOf(path: String) = path.take(path.lastIndexOfAny(charArrayOf('/', File.separatorChar)).coerceAtLeast(0))

    operator fun contains(path: String) = path in paths

    /** Whether the folder [path] holds any of them, at whatever depth. */
    fun isIn(path: String) = path.trimEnd('/') in folders

    /** Goes through what [item] leaves to delete after a move: itself, or where it holds skipped files the rest of it. */
    fun forEachMoved(item: BrowserFile, list: (String) -> List<BrowserFile>, action: (BrowserFile) -> Unit) {
        when {
            item.path in this -> Unit
            item.isDirectory && isIn(item.path) -> list(item.path).forEach { forEachMoved(it, list, action) }
            else -> action(item)
        }
    }

    companion object {
        val NONE = SkippedFiles(emptySet())
    }
}

/** A number of files and their bytes. */
data class FileAmount(val files: Int = 0, val bytes: Long = 0) {
    operator fun plus(other: FileAmount) = FileAmount(files + other.files, bytes + other.bytes)

    fun with(file: BrowserFile) = FileAmount(files + 1, bytes + file.size.coerceAtLeast(0))
}

/**
 * How the files to copy compare with what is there: [added] ones are new, [changed] ones have another size, [same] ones
 * the same. [unopposed] are the files of the items nothing stands in the way of. [skipped] are the [same] ones by path.
 */
class TransferComparison(
    val added: FileAmount,
    val changed: FileAmount,
    val same: FileAmount,
    val unopposed: FileAmount,
    val hasNewFolders: Boolean,
    val skipped: SkippedFiles,
) {
    /** What is copied with [choice]. */
    fun copied(choice: ConflictChoice): FileAmount = when (choice) {
        ConflictChoice.DIFFERENT_SIZE -> added + changed
        ConflictChoice.OVERWRITE -> added + changed + same
        ConflictChoice.SKIP -> unopposed
    }

    companion object {
        private const val MAX_DEPTH = 100

        /** Compares [items] with the content of the folder [targetPath], going through all folders on both sides. Blocks. */
        fun of(context: Context, items: List<FileEntry>, targetPath: String, isCancelled: () -> Boolean): TransferComparison {
            val isLocalSource = !items.first().path.isVirtualPath()
            val source: (String) -> List<BrowserFile> = if (isLocalSource) ::listLocal else TransferManager.getRemoteFileSystem(context, items.first().path)::listFiles
            val target: (String) -> (String) -> BrowserFile? = if (targetPath.isVirtualPath()) {
                val fileSystem = TransferManager.getRemoteFileSystem(context, targetPath);
                { folder -> fileSystem.listFiles(folder).associateBy { it.name }::get }
            } else {
                // the phone's storage takes a name in any case for the same
                { folder -> { name -> File(folder, name).takeIf { it.exists() }?.toBrowserFile() } }
            }
            val sources = items.map { if (isLocalSource) File(it.path).toBrowserFile() else with(TransferManager) { it.toBrowserFile() } }
            return compare(sources, if (targetPath.isVirtualPath()) targetPath.getVirtualInnerPath() else targetPath, source, target, isCancelled)
        }

        /** [listSource] lists a folder at the source, [openTarget] one at the target, to look up a name in it. */
        fun compare(
            items: List<BrowserFile>,
            targetDir: String,
            listSource: (String) -> List<BrowserFile>,
            openTarget: (String) -> (String) -> BrowserFile?,
            isCancelled: () -> Boolean = { false },
        ): TransferComparison {
            var added = FileAmount()
            var changed = FileAmount()
            var same = FileAmount()
            var unopposed = FileAmount()
            var hasNewFolders = false
            val samePaths = HashSet<String>()

            fun walk(item: BrowserFile, present: BrowserFile?, targetPath: String, isUnopposed: Boolean, depth: Int) {
                if (isCancelled()) throw TransferCancelledException()
                if (depth > MAX_DEPTH) throw LocalizedException(R.string.remote_error_folders_too_deep, item.path)
                if (item.isDirectory) {
                    val inside: (String) -> BrowserFile? = if (present?.isDirectory == true) openTarget(targetPath) else { _ -> null }
                    if (present == null) hasNewFolders = true
                    listSource(item.path).forEach { walk(it, inside(it.name), joinRemotePath(targetPath, it.name), isUnopposed, depth + 1) }
                    return
                }
                if (isUnopposed) unopposed = unopposed.with(item)
                when {
                    present == null -> added = added.with(item)

                    // a size a server or an archive doesn't tell is 0 or negative, then nothing says it is the same;
                    // really empty files are simply copied again
                    !present.isDirectory && item.size > 0 && present.size == item.size -> {
                        same = same.with(item)
                        samePaths.add(item.path)
                    }

                    else -> changed = changed.with(item)
                }
            }

            val top = openTarget(targetDir)
            items.forEach { item ->
                val present = top(item.name)
                walk(item, present, joinRemotePath(targetDir, item.name), present == null, 0)
            }
            return TransferComparison(added, changed, same, unopposed, hasNewFolders, SkippedFiles(samePaths))
        }

        private fun listLocal(path: String): List<BrowserFile> = File(path).listFiles().orEmpty().map { it.toBrowserFile() }
    }
}

fun File.toBrowserFile() = BrowserFile(name, path, isDirectory, if (isDirectory) 0 else length(), lastModified())
