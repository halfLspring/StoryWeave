package top.xoxoMerdian.storyweave.books

internal enum class BookFormat(val extension: String) {
    EPUB("epub"),
    TXT("txt");

    companion object {
        fun fromDocument(name: String, mimeType: String?): BookFormat? = when {
            name.endsWith(".epub", ignoreCase = true) || mimeType == "application/epub+zip" -> EPUB
            name.endsWith(".txt", ignoreCase = true) || mimeType == "text/plain" -> TXT
            else -> null
        }
    }
}

internal data class Book(
    val id: String,
    val title: String,
    val author: String?,
    val format: BookFormat,
    val locator: String?,
    val progression: Double?,
    val lastOpenedAt: Long?,
    val pages: BookPages? = null,
)

internal data class BookPages(val current: Int, val total: Int)

internal data class PageLayout(
    val fontScale: Double,
    val viewport: String,
    val chapterPages: List<Int>,
)

internal enum class ImportIssue {
    UNSUPPORTED_FORMAT,
    UNSUPPORTED_LAYOUT,
    PROTECTED,
    INVALID_TEXT,
    UNREADABLE,
    NO_SPACE,
}

internal class BookException(val issue: ImportIssue) : Exception()

internal sealed interface ImportResult {
    val name: String

    data class Added(override val name: String, val bookId: String) : ImportResult
    data class Duplicate(override val name: String) : ImportResult
    data class Failed(override val name: String, val issue: ImportIssue) : ImportResult
}
