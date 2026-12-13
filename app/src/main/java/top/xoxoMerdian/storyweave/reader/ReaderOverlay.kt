package top.xoxoMerdian.storyweave.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.readium.r2.shared.publication.Link
import top.xoxoMerdian.storyweave.R
import top.xoxoMerdian.storyweave.books.BookPages
import kotlin.math.roundToInt

internal data class Chapter(val link: Link, val depth: Int)

internal data class ReaderState(
    val title: String = "",
    val loading: Boolean = true,
    val openError: Boolean = false,
    val pageError: Boolean = false,
    val paginationFailed: Boolean = false,
    val showControls: Boolean = true,
    val fontScale: Double = 1.0,
    val pages: BookPages? = null,
    val chapters: List<Chapter> = emptyList(),
)

@Composable
internal fun ReaderOverlay(
    state: ReaderState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onChapter: (Chapter) -> Unit,
    onScale: (Int) -> Unit,
    onCloseScale: () -> Unit,
    onTopBarSize: (Int) -> Unit,
    onBottomBarSize: (Int) -> Unit,
) {
    var showContents by rememberSaveable { mutableStateOf(false) }
    var showScale by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        if (state.showControls || state.loading || state.openError) {
            Surface(
                Modifier.fillMaxWidth().align(Alignment.TopCenter).onSizeChanged { onTopBarSize(it.height) },
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onBack) { Text(stringResource(R.string.back_to_shelf)) }
                        Text(
                            state.title,
                            Modifier.weight(1f).padding(horizontal = 12.dp),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!state.loading && !state.openError && !state.pageError) {
                            val pending = if (state.paginationFailed) R.string.page_count_unavailable else R.string.paginating
                            Text(
                                state.pages?.let { stringResource(R.string.book_progress, it.current, it.total) }
                                    ?: stringResource(pending),
                                Modifier.padding(end = 10.dp),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
        when {
            state.openError -> Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.book_unavailable))
                Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
            state.loading -> Text(stringResource(R.string.loading_book), Modifier.align(Alignment.Center))
            else -> {
                if (state.pageError) Surface(Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.surface) {
                    Text(stringResource(R.string.reader_page_error), Modifier.padding(12.dp))
                }
                if (state.showControls) {
                    Surface(
                        Modifier.fillMaxWidth().align(Alignment.BottomCenter).onSizeChanged { onBottomBarSize(it.height) },
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Column {
                            HorizontalDivider()
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(onClick = onPrevious) { Text(stringResource(R.string.previous_page)) }
                                if (state.chapters.isNotEmpty()) {
                                    TextButton(onClick = { showContents = true }) { Text(stringResource(R.string.contents)) }
                                }
                                TextButton(onClick = { showScale = true }) { Text(stringResource(R.string.reader_type_size)) }
                                TextButton(onClick = onNext) { Text(stringResource(R.string.next_page)) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showContents && state.chapters.isNotEmpty()) {
        ContentsDialog(state.chapters, { showContents = false }) { chapter ->
            showContents = false
            onChapter(chapter)
        }
    }
    if (showScale && !state.openError && !state.loading) {
        val dismiss = {
            showScale = false
            onCloseScale()
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.reader_type_size)) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.font_scale, (state.fontScale * 100).roundToInt()))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onScale(-1) }, enabled = state.fontScale > 0.75) {
                            Text(stringResource(R.string.decrease_type))
                        }
                        TextButton(onClick = { onScale(1) }, enabled = state.fontScale < 2.0) {
                            Text(stringResource(R.string.increase_type))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
private fun ContentsDialog(chapters: List<Chapter>, dismiss: () -> Unit, onChapter: (Chapter) -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.contents)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(chapters) { chapter ->
                    TextButton(
                        onClick = { onChapter(chapter) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            chapter.link.title ?: stringResource(R.string.untitled_chapter),
                            Modifier.fillMaxWidth().padding(start = (chapter.depth.coerceAtMost(4) * 12).dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.done)) } },
    )
}
