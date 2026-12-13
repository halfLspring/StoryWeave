package top.xoxoMerdian.storyweave.reader

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commitNow
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Color
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.ReadingProgression
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.data.ReadError
import top.xoxoMerdian.storyweave.R
import top.xoxoMerdian.storyweave.StoryWeaveApplication
import top.xoxoMerdian.storyweave.books.BookFormat
import top.xoxoMerdian.storyweave.books.BookPages
import top.xoxoMerdian.storyweave.books.PageLayout
import top.xoxoMerdian.storyweave.ui.theme.Ink
import top.xoxoMerdian.storyweave.ui.theme.NightInk
import top.xoxoMerdian.storyweave.ui.theme.Paper
import top.xoxoMerdian.storyweave.ui.theme.StoryWeaveTheme
import kotlin.coroutines.resume
import kotlin.math.roundToInt

@OptIn(ExperimentalReadiumApi::class)
class ReaderActivity : FragmentActivity() {
    private data class SavedPosition(val locator: Locator?, val pages: BookPages?, val layout: PageLayout?)

    private val app get() = application as StoryWeaveApplication
    private val id get() = intent.getStringExtra(bookIdExtra)
    private lateinit var pages: FragmentContainerView
    private var publication: Publication? = null
    private var navigator: EpubNavigatorFragment? = null
    private var openJob: Job? = null
    private var saveJob: Job? = null
    private var lastSaved: SavedPosition? = null
    private var pageLocator: Locator? = null
    private var pageTable: PageTable? = null
    private var paginationJob: Job? = null
    private var reflowJob: Job? = null
    private var scaleAnchor: Locator? = null
    private var savedScale = 1.0
    private var renderingActive = false
    private var ui by mutableStateOf(ReaderState())

    override fun onCreate(savedInstanceState: Bundle?) {
        supportFragmentManager.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // On recreation both the visible navigator and any in-flight page counter are dummy fragments.
        supportFragmentManager.fragments.filterIsInstance<EpubNavigatorFragment>().forEach { restored ->
            supportFragmentManager.commitNow { remove(restored) }
        }
        supportFragmentManager.registerFragmentLifecycleCallbacks(webViewObserver, true)

        val root = FrameLayout(this).apply { setBackgroundColor(paperColor) }
        pages = FragmentContainerView(this).apply { id = R.id.reader_content }
        pages.addOnLayoutChangeListener { _, _, _, _, _, oldLeft, oldTop, oldRight, oldBottom ->
            if (pageTable != null && (pages.width != oldRight - oldLeft || pages.height != oldBottom - oldTop)) {
                // Cancelling a page count removes a sibling view. Wait until the parent finishes layout.
                pages.post { navigator?.let { reflow(it, it.currentLocator.value) } }
            }
        }
        val initialBarHeight = (57 * resources.displayMetrics.density).roundToInt()
        root.addView(pages, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            topMargin = initialBarHeight
            bottomMargin = initialBarHeight
        })
        val overlay = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                StoryWeaveTheme {
                    ReaderOverlay(
                        state = ui,
                        onBack = ::finish,
                        onRetry = ::openBook,
                        onPrevious = { turnPage(forward = false) },
                        onNext = { turnPage(forward = true) },
                        onChapter = ::goToChapter,
                        onScale = ::adjustScale,
                        onCloseScale = ::saveScale,
                        onTopBarSize = { reservePageSpace(top = it) },
                        onBottomBarSize = { reservePageSpace(bottom = it) },
                    )
                }
            }
        }
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        if (navigator == null) openBook()
    }

    override fun onResume() {
        super.onResume()
        renderingActive = true
        setWebViewsActive(pages, active = true)
    }

    override fun onPause() {
        renderingActive = false
        paginationJob?.cancel()
        setWebViewsActive(pages, active = false)
        saveJob?.cancel()
        saveLocation()
        saveScale()
        super.onPause()
    }

    override fun onStop() {
        openJob?.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        supportFragmentManager.unregisterFragmentLifecycleCallbacks(webViewObserver)
        super.onDestroy()
        publication?.close()
    }

    private fun openBook() {
        if (navigator != null || openJob?.isActive == true) return
        ui = ReaderState()
        openJob = lifecycleScope.launch {
            var pendingPublication: Publication? = null
            try {
                val source = id?.let { app.library.readerSource(it) } ?: error("Missing book")
                val epub = withContext(Dispatchers.IO) {
                    app.library.epubBooks.open(source.file).also { pendingPublication = it }
                }
                val locator = source.book.locator?.let(::decodeLocator)
                lastSaved = SavedPosition(locator, source.book.pages, source.pageLayout)
                savedScale = source.fontScale.coerceIn(0.75, 2.0)
                ui = ui.copy(title = source.book.title, fontScale = savedScale)
                val chapterIndices = epub.readingOrder.mapIndexed { index, link -> link.url() to index }.toMap()
                val chapterPaths = chapterIndices.keys.mapNotNullTo(hashSetOf()) { it.chapterPath }
                val failedChapterPaths = mutableSetOf<String>()
                val factory = EpubNavigatorFactory(epub).createFragmentFactory(
                    initialLocator = locator,
                    initialPreferences = preferences(savedScale),
                    paginationListener = object : EpubNavigatorFragment.PaginationListener {
                        override fun onPageChanged(pageIndex: Int, totalPages: Int, locator: Locator) {
                            if (!renderingActive || reflowJob?.isActive == true || totalPages < 1) return
                            val chapter = chapterIndices[locator.href] ?: return
                            ui = ui.copy(pageError = locator.href.chapterPath in failedChapterPaths)
                            pageLocator = locator
                            updatePage(epub, chapter, pageIndex, totalPages)
                        }
                    },
                    listener = object : EpubNavigatorFragment.Listener {
                        override fun onExternalLinkActivated(url: AbsoluteUrl) = Unit

                        override fun onResourceLoadFailed(href: Url, error: ReadError) {
                            // Readium reports failures for chapter documents and supporting resources alike.
                            val path = href.chapterPath ?: return
                            if (path !in chapterPaths) return
                            runOnUiThread {
                                failedChapterPaths.add(path)
                                if (publication === epub && navigator?.currentLocator?.value?.href?.chapterPath == path) {
                                    ui = ui.copy(pageError = true)
                                }
                            }
                        }
                    },
                    configuration = EpubNavigatorFragment.Configuration {
                        shouldApplyInsetsPadding = false
                    },
                )
                val reader = factory.instantiate(classLoader, EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment
                reader.addInputListener(DirectionalNavigationAdapter(reader, animatedTransition = false))
                reader.addInputListener(object : InputListener {
                    override fun onTap(event: TapEvent): Boolean {
                        ui = ui.copy(showControls = !ui.showControls)
                        return true
                    }
                })
                supportFragmentManager.commitNow {
                    setReorderingAllowed(true)
                    add(R.id.reader_content, reader)
                }
                publication = epub
                pendingPublication = null
                navigator = reader
                ui = ui.copy(
                    loading = false,
                    chapters = if (source.book.format == BookFormat.EPUB) flattenContents(epub.tableOfContents) else emptyList(),
                )
                store { app.library.markOpened(source.book.id) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("StoryWeave", "Could not open reader", error)
                ui = ui.copy(loading = false, openError = true)
            } finally {
                pendingPublication?.close()
            }
        }
    }

    private fun updatePage(epub: Publication, index: Int, pageIndex: Int, totalPages: Int) {
        val viewport = "${pages.width}x${pages.height}@${resources.displayMetrics.densityDpi}"
        val table = pageTable ?: PageTable(epub.readingOrder.size, ui.fontScale, viewport, lastSaved?.layout)
            .also { pageTable = it }
        val rightToLeft = navigator?.settings?.value?.readingProgression == ReadingProgression.RTL
        table.show(index, pageIndex, totalPages, rightToLeft)
        showProgress(table)
        if (ui.pages == null && !ui.paginationFailed && paginationJob?.isActive != true) {
            paginationJob = lifecycleScope.launch {
                // Avoid starting a second layout pass for every tap in the font size dialog.
                delay(250)
                try {
                    paginateChapters(epub, pages, preferences(ui.fontScale), table)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w("StoryWeave", "Could not paginate book", error)
                }
                showProgress(table)
                if (ui.pages == null) ui = ui.copy(paginationFailed = true)
            }
        }
    }

    private fun showProgress(table: PageTable) {
        ui = ui.copy(pages = table.progress())
        saveJob?.cancel()
        saveJob = lifecycleScope.launch {
            delay(700)
            saveLocation()
        }
    }

    private val Url.chapterPath: String? get() = path?.trimStart('/')

    private fun saveLocation() {
        val bookId = id ?: return
        val location = pageLocator ?: return
        val previous = lastSaved
        val position = SavedPosition(location, ui.pages, pageTable?.layout())
        if (position == previous) return
        lastSaved = position
        val json = location.toJSON().toString()
        val progression = location.locations.totalProgression
        val newLayout = position.layout?.takeUnless { it == previous?.layout }
        store(onError = { if (lastSaved == position) lastSaved = previous }) {
            app.library.savePosition(bookId, json, progression, position.pages, newLayout)
        }
    }

    private fun turnPage(forward: Boolean) {
        val reader = navigator ?: return
        val moved = if (forward) reader.goForward(animated = false) else reader.goBackward(animated = false)
        if (moved) ui = ui.copy(showControls = false)
    }

    private fun goToChapter(chapter: Chapter) {
        if (navigator?.go(chapter.link, animated = false) == true) {
            ui = ui.copy(showControls = false)
        }
    }

    private fun adjustScale(step: Int) {
        val reader = navigator ?: return
        val scale = ((ui.fontScale * 100).roundToInt() + step * 10).coerceIn(75, 200) / 100.0
        if (scale == ui.fontScale) return
        val position = scaleAnchor ?: reader.currentLocator.value.also { scaleAnchor = it }
        ui = ui.copy(fontScale = scale)
        reader.submitPreferences(preferences(scale))
        reflow(reader, position)
    }

    private fun reflow(reader: EpubNavigatorFragment, position: Locator) {
        paginationJob?.cancel()
        reflowJob?.cancel()
        saveJob?.cancel()
        pageLocator = position
        pageTable = null
        ui = ui.copy(pages = null, paginationFailed = false)
        reflowJob = lifecycleScope.launch {
            // Let Readium submit its CSS, then seek only after the WebView has laid out the new pages.
            awaitFrame()
            val current = pages.webViews().firstOrNull { it.getGlobalVisibleRect(Rect()) }
            if (current != null) withTimeoutOrNull(1_000) {
                suspendCancellableCoroutine { continuation ->
                    current.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                        override fun onComplete(requestId: Long) = continuation.resume(Unit)
                    })
                }
            }
            reader.go(position, animated = false)
        }
    }

    private fun saveScale() {
        scaleAnchor = null
        val scale = ui.fontScale
        if (navigator == null || scale == savedScale) return
        val previous = savedScale
        savedScale = scale
        store(onError = { if (savedScale == scale) savedScale = previous }) { app.library.setFontScale(scale) }
    }

    private fun store(onError: () -> Unit = {}, write: suspend () -> Unit) {
        app.storageWrites.launch {
            try {
                write()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                onError()
                Log.w("StoryWeave", "Could not save reader state", error)
            }
        }
    }

    private fun reservePageSpace(top: Int? = null, bottom: Int? = null) {
        val layout = pages.layoutParams as FrameLayout.LayoutParams
        val topMargin = top ?: layout.topMargin
        val bottomMargin = bottom ?: layout.bottomMargin
        if (layout.topMargin == topMargin && layout.bottomMargin == bottomMargin) return
        // Keep the pagination viewport stable when the controls are hidden.
        layout.topMargin = topMargin
        layout.bottomMargin = bottomMargin
        pages.layoutParams = layout
    }

    private val webViewObserver = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
            if (f is EpubNavigatorFragment) return
            setWebViewsActive(v, renderingActive)
        }
    }

    private fun setWebViewsActive(root: View, active: Boolean) {
        val webViews = root.webViews().toList()
        // Readium uses WebView for pagination. Pause both its view processing and process-wide timers.
        webViews.firstOrNull()?.let { if (active) it.resumeTimers() else it.pauseTimers() }
        webViews.forEach { webView ->
            webView.settings.allowFileAccess = false
            webView.settings.allowContentAccess = false
            if (active) webView.onResume() else webView.onPause()
        }
    }

    private fun View.webViews(): Sequence<WebView> = when (this) {
        is WebView -> sequenceOf(this)
        is ViewGroup -> children.flatMap { it.webViews() }
        else -> emptySequence()
    }

    private fun decodeLocator(json: String): Locator? = try {
        Locator.fromJSON(JSONObject(json))
    } catch (_: JSONException) {
        null
    }

    private val dark: Boolean get() =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private val paperColor: Int get() = if (dark) android.graphics.Color.BLACK else Paper.toArgb()

    private fun preferences(scale: Double) = EpubPreferences(
        theme = if (dark) Theme.DARK else Theme.LIGHT,
        backgroundColor = Color(paperColor),
        textColor = Color((if (dark) NightInk else Ink).toArgb()),
        scroll = false,
        columnCount = ColumnCount.ONE,
        verticalText = false,
        fontSize = scale,
    )

    private fun flattenContents(links: List<Link>): List<Chapter> = buildList {
        fun visit(items: List<Link>, depth: Int) {
            for (link in items) {
                add(Chapter(link, depth))
                visit(link.children, depth + 1)
            }
        }
        visit(links, 0)
    }

    companion object {
        private const val bookIdExtra = "book_id"

        internal fun intent(context: Context, bookId: String) =
            Intent(context, ReaderActivity::class.java).putExtra(bookIdExtra, bookId)
    }
}
