package top.xoxoMerdian.storyweave.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.charset.Charset
import java.util.zip.ZipFile

class TxtEpubWriterTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun decodesChineseLegacyEncodingAndEscapesMarkup() {
        val source = temp.newFile("legacy.txt")
        source.writeText("第一段 & <第二段>\r\n\r\n第三段", Charset.forName("GB18030"))
        val epub = temp.newFile("book.epub")

        TxtEpubWriter.write(source, epub, "id", "甲 & 乙") {}

        ZipFile(epub).use { zip ->
            assertEquals("mimetype", zip.entries().nextElement().name)
            val body = zip.getInputStream(zip.getEntry("OEBPS/text-1.xhtml")).bufferedReader().use { it.readText() }
            assertTrue(body.contains("第一段 &amp; &lt;第二段&gt;\n\n第三段"))
            assertTrue(body.contains("<title>甲 &amp; 乙</title>"))
        }
    }

    @Test
    fun keepsSupplementaryCharactersTogetherAcrossSectionBoundary() {
        val source = temp.newFile("long.txt")
        source.writeText("\uFEFF" + "前".repeat(32_767) + "😀结尾")
        val epub = temp.newFile("long.epub")

        TxtEpubWriter.write(source, epub, "id", "长书") {}

        ZipFile(epub).use { zip ->
            val tail = zip.getInputStream(zip.getEntry("OEBPS/text-2.xhtml")).bufferedReader().use { it.readText() }
            assertTrue(tail.contains("😀结尾"))
        }
    }

    @Test
    fun rejectsBlankOrBinaryText() {
        val source = temp.newFile("blank.txt")
        val epub = temp.newFile("blank.epub")

        for (content in listOf(" \r\n", "text\u0000")) {
            source.writeText(content)
            val failure = assertThrows(BookException::class.java) {
                TxtEpubWriter.write(source, epub, "id", "无效文本") {}
            }
            assertEquals(ImportIssue.INVALID_TEXT, failure.issue)
        }
    }
}
