package app.nodkin.ui.imports

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts

/** Android's file picker, opened in Downloads where the phone allows it. */
class PickExport : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(DocumentsContract.EXTRA_INITIAL_URI, Downloads)

    companion object {
        private val Downloads: Uri =
            DocumentsContract.buildDocumentUri("com.android.providers.downloads.documents", "downloads")

        /** Phones label CSV files in many ways, so any file can be picked. The check comes after. */
        val AnyFile = arrayOf("*/*")
    }
}
