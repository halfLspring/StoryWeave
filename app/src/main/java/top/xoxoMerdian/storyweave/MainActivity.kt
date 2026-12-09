package top.xoxoMerdian.storyweave

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import top.xoxoMerdian.storyweave.bookshelf.ShelfScreen
import top.xoxoMerdian.storyweave.bookshelf.ShelfViewModel
import top.xoxoMerdian.storyweave.reader.ReaderActivity
import top.xoxoMerdian.storyweave.ui.theme.StoryWeaveTheme

class MainActivity : ComponentActivity() {
    private val model by viewModels<ShelfViewModel>()
    private val picker = registerForActivityResult(object : ActivityResultContracts.OpenMultipleDocuments() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            super.createIntent(context, input)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
    }) { uris -> model.importFiles(uris) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            StoryWeaveTheme {
                val openId = model.state.openBookId
                LaunchedEffect(openId) {
                    if (openId != null) {
                        model.consumeOpenBook()
                        openBook(openId)
                    }
                }
                ShelfScreen(
                    state = model.state,
                    coverFile = model.library::coverFile,
                    onImport = ::pickBooks,
                    onOpen = ::openBook,
                    onRemove = model::remove,
                    onDismissResults = model::dismissResults,
                    onRetry = model::refresh,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }

    override fun onStop() {
        if (!isChangingConfigurations) model.cancelImport()
        super.onStop()
    }

    private fun pickBooks() {
        try {
            picker.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            model.showError(R.string.picker_unavailable)
        }
    }

    private fun openBook(id: String) {
        startActivity(ReaderActivity.intent(this, id))
    }
}
