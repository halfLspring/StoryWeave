package top.xoxoMerdian.storyweave

import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import top.xoxoMerdian.storyweave.books.BookPages
import top.xoxoMerdian.storyweave.books.ImportResult
import top.xoxoMerdian.storyweave.books.LibraryDatabase
import top.xoxoMerdian.storyweave.books.PageLayout
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class LibraryInstrumentedTest {
    @Test
    fun upgradingKeepsOldLocationsAndOnlyShowsPagesForTheActiveFontSize() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = Files.createTempDirectory(target.cacheDir.toPath(), "library-v1").toFile()
        val context = object : ContextWrapper(target) {
            override fun getNoBackupFilesDir(): File = folder
        }
        try {
            SQLiteDatabase.openOrCreateDatabase(File(folder, "library.db"), null).use { db ->
                db.execSQL(
                    """CREATE TABLE books (id TEXT PRIMARY KEY, title TEXT, author TEXT, format TEXT,
                        added_at INTEGER, last_opened_at INTEGER, locator TEXT, progression REAL)""",
                )
                db.execSQL("CREATE TABLE reading_settings (id INTEGER PRIMARY KEY, font_scale REAL)")
                db.execSQL("INSERT INTO books VALUES ('id', 'Book', NULL, 'EPUB', 1, 2, 'locator', 0.3)")
                db.version = 1
            }
            LibraryDatabase(context).use { database ->
                val old = database.list().single()
                assertEquals("locator", old.locator)
                assertEquals(0.3, old.progression)
                assertNull(old.pages)
                val layout = PageLayout(1.0, "portrait", listOf(4, 6))
                database.savePosition(old.id, "locator", 0.3, BookPages(4, 10), layout)
                database.savePosition(old.id, "next", 0.4, BookPages(5, 10), null)
                assertEquals(BookPages(5, 10), database.list().single().pages)
                assertEquals(layout, database.pageLayout(old.id))
                database.setFontScale(1.2)
                assertNull(database.list().single().pages)
                assertEquals("next", database.find(old.id)?.locator)
            }
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun privateCopyAndPositionSurviveRenameAndDuplicate() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as StoryWeaveApplication
        val library = app.library
        val original = File.createTempFile("storyweave-original-", ".txt", app.cacheDir)
        val renamed = File(app.cacheDir, "copy-${original.name}")
        var bookId: String? = null
        try {
            original.writeText("甲乙丙丁。${original.name}\n第二段。", Charset.forName("GB18030"))
            val imported = library.import(Uri.fromFile(original)) as ImportResult.Added
            bookId = imported.bookId
            assertTrue(original.renameTo(renamed))
            val source = requireNotNull(library.readerSource(imported.bookId))
            assertTrue(source.file.isFile)
            val publication = library.epubBooks.open(source.file)
            try {
                val locator = requireNotNull(publication.locatorFromLink(publication.readingOrder.first()))
                val json = locator.toJSON().toString()
                library.savePosition(imported.bookId, json, 0.3)
                assertTrue(library.import(Uri.fromFile(renamed)) is ImportResult.Duplicate)
                val stored = library.readerSource(imported.bookId)
                assertNotNull(stored)
                assertEquals(json, stored?.book?.locator)
                assertEquals(0.3, stored?.book?.progression)
            } finally {
                publication.close()
            }
            assertTrue(library.remove(imported.bookId))
            assertNull(library.readerSource(imported.bookId))
            assertFalse(source.file.exists())
            assertTrue(renamed.isFile)
        } finally {
            bookId?.let { library.remove(it) }
            original.delete()
            renamed.delete()
        }
    }
}
