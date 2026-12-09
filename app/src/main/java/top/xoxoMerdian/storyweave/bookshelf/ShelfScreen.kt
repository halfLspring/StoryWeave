package top.xoxoMerdian.storyweave.bookshelf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.xoxoMerdian.storyweave.R
import top.xoxoMerdian.storyweave.books.Book
import top.xoxoMerdian.storyweave.books.ImportIssue
import top.xoxoMerdian.storyweave.books.ImportResult
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShelfScreen(
    state: ShelfState,
    coverFile: (Book) -> File,
    onImport: () -> Unit,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismissResults: () -> Unit,
    onRetry: () -> Unit,
) {
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                actions = {
                    if (state.books.isNotEmpty()) {
                        TextButton(onClick = onImport, enabled = state.importProgress == null) {
                            Text(stringResource(R.string.import_books))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            state.importProgress?.let { progress ->
                Text(
                    stringResource(R.string.importing_book, progress.current, progress.total),
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            state.error?.let { error ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(error), Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
            }
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.loading_shelf))
                }
                state.books.isEmpty() -> EmptyShelf(onImport, state.importProgress == null)
                else -> LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    items(state.books, key = { it.id }) { book ->
                        BookRow(book, coverFile(book), { onOpen(book.id) }, { removeId = book.id })
                        HorizontalDivider(Modifier.padding(start = 70.dp))
                    }
                }
            }
        }
    }

    state.books.firstOrNull { it.id == removeId }?.let { book ->
        AlertDialog(
            onDismissRequest = { removeId = null },
            title = { Text(stringResource(R.string.remove_book_title, book.title)) },
            text = { Text(stringResource(R.string.remove_book_message)) },
            confirmButton = {
                TextButton(onClick = {
                    removeId = null
                    onRemove(book.id)
                }) {
                    Text(stringResource(R.string.remove_book))
                }
            },
            dismissButton = { TextButton(onClick = { removeId = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    state.results?.let { ImportResults(it, onDismissResults) }
}

@Composable
private fun EmptyShelf(onImport: () -> Unit, enabled: Boolean) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.empty_shelf), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.empty_shelf_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onImport, enabled = enabled, modifier = Modifier.padding(top = 6.dp)) {
            Text(stringResource(R.string.import_books))
        }
    }
}

@Composable
private fun BookRow(book: Book, file: File, onOpen: () -> Unit, onRemove: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    val actionsLabel = stringResource(R.string.book_actions, book.title)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpen)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Cover(book, file)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                book.author?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    book.progression?.let { stringResource(R.string.book_progress, (it.coerceIn(0.0, 1.0) * 100).roundToInt()) }
                        ?: stringResource(if (book.lastOpenedAt == null) R.string.unread else R.string.currently_reading),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.semantics { contentDescription = actionsLabel }) {
                Text("⋮", style = MaterialTheme.typography.titleLarge)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.remove_book)) },
                    onClick = {
                        menuOpen = false
                        onRemove()
                    },
                )
            }
        }
    }
}

@Composable
private fun Cover(book: Book, file: File) {
    val bitmap by produceState<Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { if (file.isFile) BitmapFactory.decodeFile(file.path) else null }
    }
    Box(
        Modifier.size(width = 52.dp, height = 72.dp).clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val cover = bitmap
        if (cover != null) {
            Image(cover.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(book.format.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ImportResults(results: List<ImportResult>, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.import_results)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(
                        R.string.import_summary,
                        results.count { it is ImportResult.Added },
                        results.count { it is ImportResult.Duplicate },
                        results.count { it is ImportResult.Failed },
                    ),
                )
                LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(results) { item ->
                        val message = when (item) {
                            is ImportResult.Added -> R.string.import_added
                            is ImportResult.Duplicate -> R.string.import_duplicate
                            is ImportResult.Failed -> item.issue.message
                        }
                        Column {
                            Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(message),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (item is ImportResult.Failed) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.done)) } },
    )
}

internal val ImportIssue.message: Int get() = when (this) {
    ImportIssue.UNSUPPORTED_FORMAT -> R.string.import_unsupported_format
    ImportIssue.UNSUPPORTED_LAYOUT -> R.string.import_unsupported_layout
    ImportIssue.PROTECTED -> R.string.import_protected
    ImportIssue.INVALID_TEXT -> R.string.import_invalid_text
    ImportIssue.UNREADABLE -> R.string.import_unreadable
    ImportIssue.NO_SPACE -> R.string.import_no_space
}
