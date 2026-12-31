package dev.mseok.harugarden

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.system.WeeklyBackup
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Robolectric

class BackupTest : Outside() {
    private val folder by lazy { File(app.cacheDir, "chosen").apply { mkdirs() } }
    private val documents by lazy { Robolectric.buildContentProvider(FakeDocuments::class.java).create("docs").get().also { it.folder = folder } }
    private val tree = DocumentsContract.buildTreeDocumentUri("docs", "root").toString()
    private fun run(last: Long, today: Long = saturday) = runBlocking { WeeklyBackup.run(app, store, tree, last, today) }

    @Test fun `once a week a copy is saved and the newest four stay`() {
        documents; plant(pill()); runBlocking { store.keepCopy(saturday) }
        for (day in 1..5) File(folder, "harugarden-auto-2026-12-0$day.json").writeText("old"); File(folder, "mine.json").writeText("not ours")
        assertNull("not due", run(saturday - 6))
        assertEquals(true, run(saturday - 7)); assertEquals("$saturday", pref(Prefs.BACKUP_DAY))
        assertEquals(store.copy.readText(), File(folder, "harugarden-auto-2027-01-02.json").readText())
        assertEquals(listOf("harugarden-auto-2026-12-03.json", "harugarden-auto-2026-12-04.json", "harugarden-auto-2026-12-05.json", "harugarden-auto-2027-01-02.json", "mine.json"), folder.list()!!.sorted())
        documents.locked = true; assertEquals("saved, although nothing could be tidied up", true, run(saturday, saturday + 7))
    }

    @Test fun `half a file is not left behind`() {
        documents.full = true; plant(pill()); runBlocking { store.keepCopy(saturday) }
        assertEquals(false, run(0)); assertEquals(0, folder.list()!!.size); assertNull("and it is tried again", pref(Prefs.BACKUP_DAY))
    }
}

/** A folder of the user, as the file picker hands it out. */
class FakeDocuments : ContentProvider() {
    lateinit var folder: File
    var full = false
    var locked = false
    private fun file(uri: Uri) = File(folder, DocumentsContract.getDocumentId(uri))
    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val uri = extras!!.getParcelable<Uri>("uri")!!
        if (method == "android:deleteDocument") { check(file(uri).delete()); return Bundle() }
        val name = extras.getString("_display_name")!!
        File(folder, name).createNewFile()
        return Bundle().apply { putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(uri, name)) }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = if (full) throw FileNotFoundException("no space") else ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?) = MatrixCursor(projection).apply { check(!locked); folder.list()!!.forEach { addRow(arrayOf(it, it)) } }
    override fun query(uri: Uri, projection: Array<out String>?, args: Bundle?, stop: CancellationSignal?) = query(uri, projection, null, null, null)
    override fun onCreate() = true
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
