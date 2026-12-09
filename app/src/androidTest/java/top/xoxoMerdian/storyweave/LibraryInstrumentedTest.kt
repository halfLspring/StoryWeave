package top.xoxoMerdian.storyweave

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
import top.xoxoMerdian.storyweave.books.ImportResult
import java.io.File
import java.nio.charset.Charset

@RunWith(AndroidJUnit4::class)
class LibraryInstrumentedTest {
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
