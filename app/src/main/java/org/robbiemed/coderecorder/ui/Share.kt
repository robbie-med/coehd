package org.robbiemed.coderecorder.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import androidx.core.content.FileProvider
import java.io.File

/** Everything leaves the phone only through these, and only on a user action. */
object Share {
    private fun authority(ctx: Context) = ctx.packageName + ".files"

    fun writeExport(ctx: Context, name: String, content: String): Uri {
        val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
        // Old exports are not kept around.
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
        val f = File(dir, name)
        f.writeText(content)
        return FileProvider.getUriForFile(ctx, authority(ctx), f)
    }

    fun fileUri(ctx: Context, path: String): Uri = FileProvider.getUriForFile(ctx, authority(ctx), File(path))

    fun send(ctx: Context, uris: List<Uri>, mime: String, title: String) {
        if (uris.isEmpty()) return
        val i = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        i.type = mime
        i.putExtra(Intent.EXTRA_SUBJECT, title)
        i.clipData = ClipData.newRawUri(title, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    fun copy(ctx: Context, text: String) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText("Code record", text)
        // Keep it out of clipboard previews (Android 13+).
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        cm.setPrimaryClip(clip)
    }
}
