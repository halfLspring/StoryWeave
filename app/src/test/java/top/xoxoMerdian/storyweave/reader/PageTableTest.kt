package top.xoxoMerdian.storyweave.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.xoxoMerdian.storyweave.books.BookPages
import top.xoxoMerdian.storyweave.books.PageLayout

class PageTableTest {
    private val cached = PageLayout(1.0, "portrait", listOf(2, 5, 1))

    @Test
    fun countsEveryChapterAndPrefersVisibleMeasurements() {
        val table = PageTable(3, 1.0, "portrait", null)
        table.show(0, 0, 2, false)
        assertNull(table.progress())
        table.show(1, 0, 5, false)
        table.measured(1, 4)
        table.measured(2, 1)
        assertEquals(BookPages(3, 8), table.progress())
        table.show(2, 0, 1, false)
        assertEquals(8, table.progress()?.current)
        table.show(0, 0, 2, false)
        assertEquals(1, table.progress()?.current)
    }

    @Test
    fun onlyReusesCountsForMatchingLayout() {
        val table = PageTable(3, 1.0, "portrait", cached)
        table.show(1, 1, 5, false)
        assertEquals(BookPages(4, 8), table.progress())
        for (changed in listOf(
            PageTable(3, 1.2, "portrait", cached),
            PageTable(3, 1.0, "landscape", cached),
            PageTable(4, 1.0, "portrait", cached),
        )) {
            changed.show(1, 1, 7, false)
            assertNull(changed.progress())
        }
    }

    @Test
    fun resumesInterruptedPaginationAndRebuildsOffsetsWhenAChapterReflows() {
        val partial = PageTable(3, 1.0, "portrait", null)
        partial.show(1, 0, 5, false)
        partial.measured(2, 1)
        val resumed = PageTable(3, 1.0, "portrait", partial.layout())
        assertEquals(listOf(0), resumed.missingChapters())
        resumed.measured(0, 2)
        resumed.show(1, 0, 5, false)
        assertEquals(BookPages(3, 8), resumed.progress())
        resumed.show(0, 0, 3, false)
        resumed.show(1, 0, 5, false)
        assertEquals(BookPages(4, 9), resumed.progress())
    }

    @Test
    fun respectsPhysicalPageOrderAndBounds() {
        val table = PageTable(1, 1.0, "portrait", null)
        table.show(0, 4, 5, true)
        assertEquals(1, table.progress()?.current)
        table.show(0, 0, 5, true)
        assertEquals(5, table.progress()?.current)
        table.show(0, 4, 1, false)
        assertEquals(1, table.progress()?.current)
        assertEquals(1, table.progress()?.total)
    }
}
