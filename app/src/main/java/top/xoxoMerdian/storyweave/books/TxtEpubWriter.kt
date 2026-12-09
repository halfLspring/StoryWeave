package top.xoxoMerdian.storyweave.books

import java.io.File
import java.io.InputStreamReader
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal object TxtEpubWriter {
    private const val sectionSize = 32_768
    private const val xhtmlNamespace = "http://www.w3.org/1999/xhtml"

    fun write(
        source: File,
        destination: File,
        bookId: String,
        title: String,
        checkCancellation: () -> Unit,
    ) {
        try {
            writeEpub(source, destination, bookId, title, Charsets.UTF_8, checkCancellation)
        } catch (_: CharacterCodingException) {
            if (source.inputStream().use { it.read() == 0xEF && it.read() == 0xBB && it.read() == 0xBF }) {
                throw BookException(ImportIssue.INVALID_TEXT)
            }
            try {
                writeEpub(source, destination, bookId, title, Charset.forName("GB18030"), checkCancellation)
            } catch (_: CharacterCodingException) {
                throw BookException(ImportIssue.INVALID_TEXT)
            }
        }
    }

    private fun writeEpub(
        source: File,
        destination: File,
        bookId: String,
        title: String,
        charset: Charset,
        checkCancellation: () -> Unit,
    ) {
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val titleXml = title.escapedXml()
        ZipOutputStream(destination.outputStream().buffered()).use { zip ->
            zip.setLevel(Deflater.BEST_SPEED)
            val mime = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mime.size.toLong()
                crc = CRC32().apply { update(mime) }.value
            })
            zip.write(mime)
            zip.closeEntry()

            zip.writeEntry("META-INF/container.xml", containerXml)
            zip.writeEntry("OEBPS/reader.css", ".text { white-space: pre-wrap; overflow-wrap: anywhere; }")
            var sections = 0
            var hasText = false
            InputStreamReader(source.inputStream().buffered(), decoder).use { reader ->
                val buffer = CharArray(8192)
                val section = StringBuilder(sectionSize + buffer.size)
                var firstRead = true
                while (true) {
                    checkCancellation()
                    val count = reader.read(buffer)
                    if (count < 0) break
                    val start = if (firstRead && buffer[0] == '\uFEFF') 1 else 0
                    firstRead = false
                    for (index in start until count) {
                        val character = buffer[index]
                        if (character.isInvalidXml()) throw BookException(ImportIssue.INVALID_TEXT)
                        if (!character.isWhitespace()) hasText = true
                    }
                    section.append(buffer, start, count - start)
                    if (section.length >= sectionSize) {
                        val newline = section.lastIndexOf('\n', sectionSize - 1)
                        var end = if (newline >= sectionSize / 2) newline + 1 else sectionSize
                        if (section[end - 1].isHighSurrogate() || section[end - 1] == '\r') end--
                        zip.writeSection(++sections, titleXml, section.substring(0, end))
                        section.delete(0, end)
                    }
                }
                if (section.isNotEmpty()) zip.writeSection(++sections, titleXml, section.toString())
            }
            if (!hasText) throw BookException(ImportIssue.INVALID_TEXT)
            zip.writeEntry("OEBPS/nav.xhtml", navigation(titleXml))
            zip.writeEntry("OEBPS/package.opf", packageDocument(bookId, titleXml, sections))
        }
    }

    private fun ZipOutputStream.writeSection(number: Int, title: String, text: String) {
        val body = text.replace("\r\n", "\n").replace('\r', '\n').escapedXml()
        writeEntry(
            "OEBPS/text-$number.xhtml",
            """<html xmlns="$xhtmlNamespace"><head><title>$title</title>
                <link rel="stylesheet" type="text/css" href="reader.css"/></head>
                <body><p class="text">$body</p></body></html>""".trimIndent(),
        )
    }

    private fun navigation(title: String): String =
        """<html xmlns="$xhtmlNamespace" xmlns:epub="http://www.idpf.org/2007/ops">
            <head><title>$title</title></head><body><nav epub:type="toc">
            <ol><li><a href="text-1.xhtml">$title</a></li></ol></nav></body></html>""".trimIndent()

    private fun packageDocument(bookId: String, title: String, sections: Int): String = buildString {
        append(
            """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="book-id">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="book-id">urn:sha256:$bookId</dc:identifier>
                <dc:title>$title</dc:title><dc:language>und</dc:language>
                <meta property="dcterms:modified">2000-01-01T00:00:00Z</meta></metadata>
                <manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                <item id="css" href="reader.css" media-type="text/css"/>""".trimIndent(),
        )
        for (number in 1..sections) {
            append("<item id=\"text-$number\" href=\"text-$number.xhtml\" media-type=\"application/xhtml+xml\"/>")
        }
        append("</manifest><spine>")
        for (number in 1..sections) append("<itemref idref=\"text-$number\"/>")
        append("</spine></package>")
    }

    private fun ZipOutputStream.writeEntry(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun Char.isInvalidXml(): Boolean =
        (this < ' ' && this != '\t' && this != '\r' && this != '\n') || this == '\uFFFE' || this == '\uFFFF'

    private fun String.escapedXml(): String = replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private val containerXml =
        """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0">
            <rootfiles><rootfile full-path="OEBPS/package.opf" media-type="application/oebps-package+xml"/></rootfiles>
            </container>""".trimIndent()
}
