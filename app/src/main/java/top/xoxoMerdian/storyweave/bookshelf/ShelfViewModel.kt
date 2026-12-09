package top.xoxoMerdian.storyweave.bookshelf

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.xoxoMerdian.storyweave.R
import top.xoxoMerdian.storyweave.StoryWeaveApplication
import top.xoxoMerdian.storyweave.books.Book
import top.xoxoMerdian.storyweave.books.ImportResult

internal data class ShelfState(
    val books: List<Book> = emptyList(),
    val loading: Boolean = true,
    val importProgress: ImportProgress? = null,
    val results: List<ImportResult>? = null,
    val openBookId: String? = null,
    @param:StringRes val error: Int? = null,
)

internal data class ImportProgress(val current: Int, val total: Int)

internal class ShelfViewModel(application: Application) : AndroidViewModel(application) {
    val library = (application as StoryWeaveApplication).library
    var state by mutableStateOf(ShelfState())
        private set
    private var importJob: Job? = null
    private var refreshJob: Job? = null

    fun refresh() {
        if (refreshJob?.isActive == true || importJob?.isActive == true) return
        refreshJob = viewModelScope.launch { loadBooks() }
    }

    fun importFiles(uris: List<Uri>) {
        val documents = uris.distinct()
        if (documents.isEmpty() || importJob?.isActive == true) return

        importJob = viewModelScope.launch {
            val results = mutableListOf<ImportResult>()
            state = state.copy(error = null, results = null)
            try {
                documents.forEachIndexed { index, uri ->
                    state = state.copy(importProgress = ImportProgress(index + 1, documents.size))
                    results += library.import(uri)
                }
                loadBooks()
                val added = results.singleOrNull() as? ImportResult.Added
                state = state.copy(
                    openBookId = added?.bookId,
                    results = if (added == null) results.toList() else null,
                )
            } catch (error: CancellationException) {
                if (results.isNotEmpty()) state = state.copy(results = results.toList())
                throw error
            } catch (error: Exception) {
                Log.w("StoryWeave", "Could not import books", error)
                state = state.copy(error = R.string.shelf_unavailable, results = results.takeIf { it.isNotEmpty() })
            } finally {
                state = state.copy(importProgress = null)
            }
        }
    }

    fun cancelImport() { importJob?.cancel() }

    fun remove(id: String) {
        viewModelScope.launch {
            try {
                val removed = library.remove(id)
                loadBooks()
                if (!removed) showError(R.string.remove_book_failed)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("StoryWeave", "Could not remove book", error)
                showError(R.string.remove_book_failed)
            }
        }
    }

    fun consumeOpenBook() { state = state.copy(openBookId = null) }

    fun dismissResults() { state = state.copy(results = null) }

    fun showError(@StringRes message: Int) { state = state.copy(error = message) }

    private suspend fun loadBooks() {
        try {
            state = state.copy(books = library.list(), loading = false, error = null)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("StoryWeave", "Could not load books", error)
            state = state.copy(loading = false, error = R.string.shelf_unavailable)
        }
    }
}
