package top.xoxoMerdian.storyweave.books

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

internal class LibraryDatabase(context: Context) : SQLiteOpenHelper(
    context,
    File(context.noBackupFilesDir, "library.db").absolutePath,
    null,
    2,
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE books (
                id TEXT PRIMARY KEY NOT NULL,
                title TEXT NOT NULL,
                author TEXT,
                format TEXT NOT NULL,
                added_at INTEGER NOT NULL,
                last_opened_at INTEGER,
                locator TEXT,
                progression REAL
            )""".trimIndent(),
        )
        db.execSQL("CREATE TABLE reading_settings (id INTEGER PRIMARY KEY CHECK (id = 1), font_scale REAL NOT NULL)")
        addPageColumns(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) addPageColumns(db)
    }

    private fun addPageColumns(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE books ADD COLUMN page_scale REAL")
        db.execSQL("ALTER TABLE books ADD COLUMN page_viewport TEXT")
        db.execSQL("ALTER TABLE books ADD COLUMN chapter_pages TEXT")
        db.execSQL("ALTER TABLE books ADD COLUMN current_page INTEGER")
        db.execSQL("ALTER TABLE books ADD COLUMN total_pages INTEGER")
    }

    fun list(): List<Book> = readableDatabase.query(
        "books", bookColumns, null, null, null, null, "last_opened_at DESC, added_at DESC, id",
    ).use { cursor ->
        val scale = fontScale()
        buildList { while (cursor.moveToNext()) add(cursor.book(scale)) }
    }

    fun find(id: String): Book? = readableDatabase.query(
        "books", bookColumns, "id = ?", arrayOf(id), null, null, null,
    ).use { cursor -> if (cursor.moveToFirst()) cursor.book(fontScale()) else null }

    // Only the reader needs the individual chapter counts. Zero marks a chapter still to measure.
    fun pageLayout(id: String): PageLayout? = readableDatabase.query(
        "books", arrayOf("page_scale", "page_viewport", "chapter_pages"),
        "id = ? AND chapter_pages IS NOT NULL", arrayOf(id), null, null, null,
    ).use { cursor ->
        if (!cursor.moveToFirst()) return null
        val counts = cursor.getString(2).split(',').map { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }
        PageLayout(cursor.getDouble(0), cursor.getString(1), counts)
    }

    fun contains(id: String): Boolean = readableDatabase.query(
        "books", arrayOf("id"), "id = ?", arrayOf(id), null, null, null,
    ).use { it.moveToFirst() }

    fun ids(): Set<String> = readableDatabase.query(
        "books", arrayOf("id"), null, null, null, null, null,
    ).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    fun add(id: String, title: String, author: String?, format: BookFormat) {
        val values = ContentValues().apply {
            put("id", id)
            put("title", title)
            put("author", author)
            put("format", format.name)
            put("added_at", System.currentTimeMillis())
        }
        writableDatabase.insertOrThrow("books", null, values)
    }

    fun remove(id: String) {
        writableDatabase.delete("books", "id = ?", arrayOf(id))
    }

    fun markOpened(id: String) = update(id, ContentValues().apply {
        put("last_opened_at", System.currentTimeMillis())
    })

    fun savePosition(
        id: String,
        locator: String,
        progression: Double?,
        pages: BookPages?,
        newLayout: PageLayout?,
    ) = update(id, ContentValues().apply {
        put("locator", locator)
        put("progression", progression)
        put("current_page", pages?.current)
        put("total_pages", pages?.total)
        if (newLayout != null) {
            put("page_scale", newLayout.fontScale)
            put("page_viewport", newLayout.viewport)
            put("chapter_pages", newLayout.chapterPages.joinToString(","))
        }
    })

    fun fontScale(): Double = readableDatabase.query(
        "reading_settings", arrayOf("font_scale"), "id = 1", null, null, null, null,
    ).use { if (it.moveToFirst()) it.getDouble(0) else 1.0 }

    fun setFontScale(scale: Double) {
        writableDatabase.replaceOrThrow("reading_settings", null, ContentValues().apply {
            put("id", 1)
            put("font_scale", scale)
        })
    }

    private fun update(id: String, values: ContentValues) {
        writableDatabase.update("books", values, "id = ?", arrayOf(id))
    }

    private fun Cursor.book(scale: Double) = Book(
        id = getString(0),
        title = getString(1),
        author = getString(2),
        format = BookFormat.valueOf(getString(3)),
        locator = getString(4),
        progression = if (isNull(5)) null else getDouble(5),
        lastOpenedAt = if (isNull(6)) null else getLong(6),
        pages = if (isNull(8) || scale != getDouble(7)) null else BookPages(getInt(8), getInt(9)),
    )

    private val bookColumns = arrayOf(
        "id", "title", "author", "format", "locator", "progression", "last_opened_at",
        "page_scale", "current_page", "total_pages",
    )
}
