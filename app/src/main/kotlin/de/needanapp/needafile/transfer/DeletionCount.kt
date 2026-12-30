package de.needanapp.needafile.transfer

import android.content.Context
import de.needanapp.needafile.core.FileEntry
import de.needanapp.needafile.files.getVirtualInnerPath
import de.needanapp.needafile.files.isVirtualPath
import de.needanapp.needafile.remote.TransferCancelledException
import java.io.File
import java.nio.file.Files

/** What deleting some items removes: files and folders, the items themselves among them, and the bytes of the files. */
data class DeletionCount(val files: Int, val folders: Int, val bytes: Long) {
    companion object {
        /** Goes through [items] with all their content. Links are counted themselves, never followed. Blocks. */
        fun of(context: Context, items: List<FileEntry>, isCancelled: () -> Boolean): DeletionCount {
            var files = 0
            var folders = 0
            var bytes = 0L
            fun check() {
                if (isCancelled()) throw TransferCancelledException()
            }

            fun walk(file: File) {
                check()
                val isLink = Files.isSymbolicLink(file.toPath())
                if (file.isDirectory && !isLink) {
                    folders++
                    file.listFiles()?.forEach { walk(it) }
                } else {
                    files++
                    if (!isLink) bytes += file.length()
                }
            }

            val first = items.first().path
            if (!first.isVirtualPath()) {
                items.forEach { walk(File(it.path)) }
            } else {
                val fileSystem = TransferManager.getRemoteFileSystem(context, first)
                fun walkVirtual(path: String, isDirectory: Boolean, size: Long) {
                    check()
                    if (isDirectory) {
                        folders++
                        fileSystem.listFiles(path).forEach { walkVirtual(it.path, it.isDirectory, it.size) }
                    } else {
                        files++
                        bytes += size.coerceAtLeast(0)
                    }
                }
                items.forEach { walkVirtual(it.path.getVirtualInnerPath(), it.isDirectory, it.size) }
            }
            return DeletionCount(files, folders, bytes)
        }
    }
}
