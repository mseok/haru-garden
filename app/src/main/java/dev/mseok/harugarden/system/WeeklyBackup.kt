package dev.mseok.harugarden.system

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.Store
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Puts the daily copy into a folder of the user's choice once a week, and keeps the newest four. */
object WeeklyBackup {
    private const val KEEP = 4
    private val ours = Regex("harugarden-auto-\\d{4}-\\d{2}-\\d{2}.*\\.json")

    /** Null when nothing was due, otherwise whether it worked. */
    suspend fun run(context: Context, store: Store, folder: String?, last: Long, today: Long): Boolean? = withContext(Dispatchers.IO) {
        if (folder == null || today - last < 7 || !store.copy.exists()) return@withContext null
        runCatching {
            val resolver = context.contentResolver
            val tree = Uri.parse(folder)
            val root = DocumentsContract.getTreeDocumentId(tree)
            val file = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, root), "application/json", "harugarden-auto-${LocalDate.ofEpochDay(today)}.json")!!
            runCatching { resolver.openOutputStream(file)!!.use { out -> store.copy.inputStream().use { it.copyTo(out) } } }
                .onFailure { runCatching { DocumentsContract.deleteDocument(resolver, file) } } // Half a file would push out a good one later.
                .getOrThrow()
            store.setPref(Prefs.BACKUP_DAY, "$today")
            runCatching { tidy(resolver, tree, root) } // The copy is safe, even if an old one cannot be removed.
        }.isSuccess
    }

    private fun tidy(resolver: ContentResolver, tree: Uri, root: String) {
        val old = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, root), arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)!!.use { c ->
            buildList { while (c.moveToNext()) if (ours.matches(c.getString(1))) add(c.getString(1) to c.getString(0)) }
        }.sortedByDescending { it.first }.drop(KEEP)
        old.forEach { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, it.second)) }
    }
}
