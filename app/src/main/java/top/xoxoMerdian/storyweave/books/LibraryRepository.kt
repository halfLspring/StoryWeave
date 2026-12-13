package top.xoxoMerdian.storyweave.books

import android.content.Context
import android.database.sqlite.SQLiteFullException
import android.net.Uri
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

internal class LibraryRepository(context: Context) {
    private val resolver = context.contentResolver
    private val database = LibraryDatabase(context)
    private val bookDirectory = File(context.noBackupFilesDir, "books")
    private val libraryIo = Dispatchers.IO.limitedParallelism(1)
    private val libraryLock = Mutex()
    private var recovered = false
    val epubBooks = EpubBooks(context)

    suspend fun list(): List<Book> = withLibrary { database.list() }

    suspend fun import(uri: Uri): ImportResult = withLibrary {
        var name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "—"
        try {
            name = displayName(uri) ?: name
            val format = BookFormat.fromDocument(name, resolver.getType(uri))
                ?: throw BookException(ImportIssue.UNSUPPORTED_FORMAT)
            importDocument(uri, name, format)
        } catch (error: CancellationException) {
            throw error
        } catch (error: BookException) {
            ImportResult.Failed(name, error.issue)
        } catch (error: Exception) {
            Log.w("StoryWeave", "Book import failed", error)
            ImportResult.Failed(name, if (isStorageFull(error)) ImportIssue.NO_SPACE else ImportIssue.UNREADABLE)
        }
    }

    suspend fun remove(id: String): Boolean = withLibrary {
        database.remove(id)
        val directory = directoryFor(id)
        !directory.exists() || directory.deleteRecursively()
    }

    suspend fun readerSource(id: String): ReaderSource? = withLibrary {
        val book = database.find(id) ?: return@withLibrary null
        val file = File(directoryFor(book.id), if (book.format == BookFormat.EPUB) "source.epub" else "reader.epub")
        if (!file.isFile) return@withLibrary null
        ReaderSource(book, file, database.fontScale(), database.pageLayout(id))
    }

    fun coverFile(book: Book): File = File(directoryFor(book.id), "cover.png")

    suspend fun markOpened(id: String) = withLibrary { database.markOpened(id) }

    suspend fun savePosition(
        id: String,
        locator: String,
        progression: Double?,
        pages: BookPages? = null,
        newLayout: PageLayout? = null,
    ) = withLibrary {
        database.savePosition(id, locator, progression, pages, newLayout)
    }

    suspend fun setFontScale(scale: Double) = withLibrary { database.setFontScale(scale) }

    private suspend fun importDocument(uri: Uri, name: String, format: BookFormat): ImportResult {
        val staging = Files.createTempDirectory(bookDirectory.toPath(), ".import-").toFile()
        try {
            val source = File(staging, "source.${format.extension}")
            val id = copyAndHash(uri, source)
            if (database.contains(id)) return ImportResult.Duplicate(name)
            val fallbackTitle = name.substringBeforeLast('.').trim().ifBlank { name }
            val context = currentCoroutineContext()
            val readerFile = when (format) {
                BookFormat.EPUB -> source
                BookFormat.TXT -> File(staging, "reader.epub").also {
                    TxtEpubWriter.write(source, it, id, fallbackTitle) { context.ensureActive() }
                }
            }
            val publication = epubBooks.open(readerFile)
            val title: String
            val author: String?
            try {
                title = publication.metadata.title?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackTitle
                author = publication.metadata.authors.joinToString("、") { it.name }.ifBlank { null }
                if (format == BookFormat.EPUB) {
                    val cover = File(staging, "cover.png")
                    try {
                        epubBooks.writeThumbnail(publication, source, cover)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        cover.delete()
                        Log.w("StoryWeave", "Book cover could not be read", error)
                    }
                }
            } finally {
                publication.close()
            }
            context.ensureActive()
            val target = directoryFor(id)
            if (target.exists() && !target.deleteRecursively()) throw IOException("Could not clear book directory")
            if (!staging.renameTo(target)) throw IOException("Could not save book")
            try {
                database.add(id, title, author, format)
            } catch (error: Exception) {
                target.deleteRecursively()
                throw error
            }
            return ImportResult.Added(name, id)
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    private suspend fun copyAndHash(uri: Uri, destination: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val context = currentCoroutineContext()
        val input = resolver.openInputStream(uri) ?: throw BookException(ImportIssue.UNREADABLE)
        input.use {
            destination.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    context.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    hash.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
        }
        return hash.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
    }

    private fun displayName(uri: Uri): String? = resolver.query(
        uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null
    }

    private fun directoryFor(id: String): File {
        require(id.length == 64 && id.all { it in '0'..'9' || it in 'a'..'f' })
        return File(bookDirectory, id)
    }

    private suspend fun <T> withLibrary(action: suspend () -> T): T = withContext(libraryIo) {
        libraryLock.withLock {
            if (!recovered) {
                if (!bookDirectory.isDirectory && !bookDirectory.mkdirs()) throw IOException("Could not open book directory")
                val registered = database.ids()
                bookDirectory.listFiles()?.forEach { if (it.name !in registered) it.deleteRecursively() }
                recovered = true
            }
            action()
        }
    }

    private fun isStorageFull(error: Exception): Boolean = generateSequence<Throwable>(error) { it.cause }.any {
        it is SQLiteFullException || (it is ErrnoException && it.errno == OsConstants.ENOSPC)
    }

    data class ReaderSource(val book: Book, val file: File, val fontScale: Double, val pageLayout: PageLayout?)
}
