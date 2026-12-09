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
    1,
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun list(): List<Book> = readableDatabase.query(
        "books", bookColumns, null, null, null, null, "last_opened_at DESC, added_at DESC, id",
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.book()) } }

    fun find(id: String): Book? = readableDatabase.query(
        "books", bookColumns, "id = ?", arrayOf(id), null, null, null,
    ).use { cursor -> if (cursor.moveToFirst()) cursor.book() else null }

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

    fun savePosition(id: String, locator: String, progression: Double?) = update(id, ContentValues().apply {
        put("locator", locator)
        put("progression", progression)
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

    private fun Cursor.book() = Book(
        id = getString(0),
        title = getString(1),
        author = getString(2),
        format = BookFormat.valueOf(getString(3)),
        locator = getString(4),
        progression = if (isNull(5)) null else getDouble(5),
        lastOpenedAt = if (isNull(6)) null else getLong(6),
    )

    private val bookColumns = arrayOf("id", "title", "author", "format", "locator", "progression", "last_opened_at")
}
