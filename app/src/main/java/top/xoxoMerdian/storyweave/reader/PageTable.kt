package top.xoxoMerdian.storyweave.reader

import top.xoxoMerdian.storyweave.books.BookPages
import top.xoxoMerdian.storyweave.books.PageLayout

/** Readium reports a zero-based index in one resource, in physical left-to-right order. */
internal class PageTable(
    chapterCount: Int,
    private val fontScale: Double,
    private val viewport: String,
    cached: PageLayout?,
) {
    private var snapshot = cached?.takeIf {
        it.fontScale == fontScale && it.viewport == viewport && it.chapterPages.size == chapterCount
    }
    private val counts = snapshot?.chapterPages?.toIntArray() ?: IntArray(chapterCount)
    private var offsets: List<Int>? = null
    private var chapter = -1
    private var pageInChapter = 0

    fun layout(): PageLayout = snapshot ?: PageLayout(fontScale, viewport, counts.toList()).also { snapshot = it }

    fun missingChapters(): List<Int> = counts.indices.filter { counts[it] == 0 }

    fun measured(index: Int, pages: Int) {
        // A reader can turn to this chapter while the background renderer is still loading it.
        if (counts[index] == 0) setCount(index, pages)
    }

    private fun setCount(index: Int, pages: Int) {
        if (counts[index] == pages) return
        counts[index] = pages
        snapshot = null
        offsets = null
    }

    fun show(index: Int, pageIndex: Int, totalPages: Int, rightToLeft: Boolean) {
        chapter = index
        setCount(index, totalPages)
        pageInChapter = (if (rightToLeft) totalPages - pageIndex else pageIndex + 1).coerceIn(1, totalPages)
    }

    fun progress(): BookPages? {
        if (chapter < 0) return null
        val starts = offsets ?: run {
            if (0 in counts) return null
            counts.runningFold(0, Int::plus).also { offsets = it }
        }
        return BookPages(starts[chapter] + pageInChapter, starts.last())
    }
}
