package top.xoxoMerdian.storyweave.reader

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.fragment.app.commitNow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Url
import top.xoxoMerdian.storyweave.R

/** Lay out unvisited resources with the same engine, styles and viewport as the visible reader. */
@OptIn(ExperimentalReadiumApi::class)
internal suspend fun FragmentActivity.paginateChapters(
    publication: Publication,
    viewport: View,
    preferences: EpubPreferences,
    table: PageTable,
) {
    val missing = table.missingChapters()
    if (missing.isEmpty()) return
    val order = missing.map { publication.readingOrder[it] }
    val result = MutableStateFlow<Pair<Url, Int>?>(null)
    val factory = EpubNavigatorFactory(publication).createFragmentFactory(
        initialLocator = null,
        readingOrder = order,
        initialPreferences = preferences,
        paginationListener = object : EpubNavigatorFragment.PaginationListener {
            override fun onPageChanged(pageIndex: Int, totalPages: Int, locator: Locator) {
                result.value = locator.href to totalPages
            }
        },
        configuration = EpubNavigatorFragment.Configuration { shouldApplyInsetsPadding = false },
    )
    val counter = factory.instantiate(classLoader, EpubNavigatorFragment::class.java.name) as EpubNavigatorFragment
    val parent = viewport.parent as ViewGroup
    val container = FragmentContainerView(this).apply {
        id = R.id.page_counter
        alpha = 0f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }
    parent.addView(container, 0, FrameLayout.LayoutParams(viewport.layoutParams as FrameLayout.LayoutParams))
    try {
        supportFragmentManager.commitNow { add(container.id, counter) }
        for ((index, link) in order.withIndex()) {
            if (index > 0 && !counter.go(link, animated = false)) break
            // A malformed resource may never finish loading. Release the extra WebViews in that case.
            val href = link.url()
            val measurement = withTimeoutOrNull(15_000) {
                result.filterNotNull().first { it.first == href }
            } ?: break
            table.measured(missing[index], measurement.second)
        }
    } finally {
        supportFragmentManager.commitNow(allowStateLoss = true) { remove(counter) }
        parent.removeView(container)
    }
}
