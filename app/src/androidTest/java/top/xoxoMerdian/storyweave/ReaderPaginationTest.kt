package top.xoxoMerdian.storyweave

import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.publication.Locator
import top.xoxoMerdian.storyweave.books.ImportResult
import top.xoxoMerdian.storyweave.books.TxtEpubWriter
import top.xoxoMerdian.storyweave.reader.ReaderActivity
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class ReaderPaginationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun singleChapterEpubReflowsOnTheFirstPageWithoutALocatorChange() = runBlocking<Unit> {
        val app = instrumentation.targetContext.applicationContext as StoryWeaveApplication
        val library = app.library
        val text = File.createTempFile("first-page-", ".txt", app.cacheDir)
        val epub = File(app.cacheDir, "${text.name}.epub")
        text.writeText("春江潮水连海平，海上明月共潮生。\n".repeat(500))
        TxtEpubWriter.write(text, epub, "test", text.name) {}
        val id = (library.import(Uri.fromFile(epub)) as ImportResult.Added).bookId
        val initialScale = requireNotNull(library.readerSource(id)).fontScale
        try {
            library.setFontScale(1.0)
            val result = ActivityScenario.launch<ReaderActivity>(ReaderActivity.intent(app, id)).use { scenario ->
                val (_, initial) = waitForPage { current, total -> current == 1 && total > 1 }
                click("字号")
                repeat(2) { click("增大字号") }
                click("完成")
                val (_, enlarged) = waitForPage { current, total -> current == 1 && total > initial }
                scenario.onActivity { activity ->
                    val pages = activity.findViewById<View>(R.id.reader_content)
                    pages.layoutParams = pages.layoutParams.apply { height = pages.height / 2 }
                }
                waitForPage { current, total -> current == 1 && total > enlarged }
            }
            val saved = requireNotNull(library.list().first { it.id == id }.pages)
            assertEquals(result, saved.current to saved.total)
            ActivityScenario.launch(MainActivity::class.java).use {
                awaitLabel { it == "${saved.current}/${saved.total}" }
            }
        } finally {
            library.setFontScale(initialScale)
            library.remove(id)
            text.delete()
            epub.delete()
        }
    }

    @Test
    fun wholeBookPagesFollowFontSizeAndReadingPosition() = runBlocking<Unit> {
        val app = instrumentation.targetContext.applicationContext as StoryWeaveApplication
        val library = app.library
        val file = File.createTempFile("pages-", ".txt", app.cacheDir)
        file.writeText("天地玄黄宇宙洪荒".repeat(8192) + file.name)
        val id = (library.import(Uri.fromFile(file)) as ImportResult.Added).bookId
        val source = requireNotNull(library.readerSource(id))
        try {
            library.setFontScale(1.0)
            val publication = library.epubBooks.open(source.file)
            val order = publication.readingOrder
            publication.close()
            assertEquals(3, order.size)
            val intent = ReaderActivity.intent(app, id)
            val (originalTotal, resized) = ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
                val (_, total) = waitForPage { current, count -> current == 1 && count > 3 }
                scenario.navigate { go(order.last(), animated = false) }
                waitForPage { current, count -> current == total && count == total }
                scenario.navigate { goBackward(animated = false) }
                waitForPage { current, count -> current == total - 1 && count == total }
                scenario.navigate { go(order[1], animated = false) }
                waitForPage { current, count -> current in 2 until total - 1 && count == total }
                click("字号")
                repeat(3) { click("增大字号") }
                awaitLabel { it == "130%" }
                click("完成")
                total to waitForPage { current, count -> count > total && current == (count + 1) / 2 }
            }
            val saved = requireNotNull(library.list().first { it.id == id }.pages)
            assertEquals(resized, saved.current to saved.total)
            ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
                waitForPage { current, count -> current to count == resized }
                scenario.navigate {
                    go(currentLocator.value.copy(locations = Locator.Locations(progression = 0.5)), animated = false)
                }
                // The two full sections have identical text, followed by one short final page.
                waitForPage { current, count -> count == resized.second && abs(current - count * 0.75) <= 1 }
                click("字号")
                repeat(3) { click("减小字号") }
                awaitLabel { it == "100%" }
                click("完成")
                waitForPage { current, count -> count == originalTotal && abs(current - count * 0.75) <= 1 }
            }
        } finally {
            library.setFontScale(source.fontScale)
            library.remove(id)
            file.delete()
        }
    }

    private fun ActivityScenario<ReaderActivity>.navigate(action: EpubNavigatorFragment.() -> Boolean) {
        onActivity {
            val reader = it.supportFragmentManager.findFragmentById(R.id.reader_content) as EpubNavigatorFragment
            assertTrue(reader.action())
        }
    }

    private fun waitForPage(matches: (Int, Int) -> Boolean): Pair<Int, Int> {
        val label = awaitLabel {
            val numbers = it.split("/").mapNotNull(String::toIntOrNull)
            numbers.size == 2 && matches(numbers[0], numbers[1])
        }
        val (current, total) = label.text.toString().split("/").map(String::toInt)
        return current to total
    }

    private fun click(text: String) {
        val node = awaitLabel { it == text }
        val button = generateSequence(node) { it.parent }.first { it.isClickable }
        assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun awaitLabel(matches: (String) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 20_000
        var labels: List<AccessibilityNodeInfo>
        do {
            SystemClock.sleep(100)
            val root = instrumentation.uiAutomation.rootInActiveWindow
            labels = root?.labels().orEmpty()
            labels.firstOrNull { matches(it.text.toString()) }?.let { return it }
        } while (SystemClock.elapsedRealtime() < deadline)
        error("Unexpected reader labels: ${labels.map { it.text }}")
    }

    private fun AccessibilityNodeInfo.labels(): List<AccessibilityNodeInfo> = buildList {
        if (className == "android.webkit.WebView") return@buildList
        if (text != null) add(this@labels)
        for (i in 0 until childCount) getChild(i)?.let { addAll(it.labels()) }
    }
}
