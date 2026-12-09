package top.xoxoMerdian.storyweave

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import top.xoxoMerdian.storyweave.books.LibraryRepository

class StoryWeaveApplication : Application() {
    internal val library by lazy { LibraryRepository(this) }
    internal val storageWrites = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}
