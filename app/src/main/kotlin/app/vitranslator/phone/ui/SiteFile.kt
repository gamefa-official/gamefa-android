package app.vitranslator.phone.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient

/**
 * F300 (support #1942: "the profile's picture can't be uploaded at all"): a page of the site inside the app asks for a file (the profile's picture,
 * a comment's or a message's). Android's WebView opens nothing by itself: the button did nothing, for everyone. The phone's own chooser opens
 * here, and what was chosen goes back to the page. The page is always answered, once: unanswered, it never asks again.
 */
object SiteFile {
    const val ASK = 43
    private var waiting: ValueCallback<Array<Uri>>? = null

    /** the page's "accept" list as the types the chooser knows: "image/png", ".jpg", "image/png,image/gif" in one; none: any file */
    fun types(accept: Array<String>?, byEnding: (String) -> String?): List<String> =
        accept.orEmpty().flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            .mapNotNull { if (it.startsWith(".")) byEnding(it.drop(1)) else it.takeIf { t -> '/' in t } }.distinct()

    fun ask(act: Activity, back: ValueCallback<Array<Uri>>, p: WebChromeClient.FileChooserParams): Boolean {
        waiting?.onReceiveValue(null)
        waiting = back
        val t = types(p.acceptTypes) { android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
        val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(t.singleOrNull() ?: "*/*")
        if (t.size > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, t.toTypedArray())
        if (p.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        return try {
            @Suppress("DEPRECATION")
            act.startActivityForResult(i, ASK)
            true
        } catch (e: Exception) {
            android.util.Log.w("gfa-site", "no chooser", e)
            picked(Activity.RESULT_CANCELED, null)
            true
        }
    }

    fun picked(resultCode: Int, data: Intent?) {
        val back = waiting ?: return
        waiting = null
        val uris = if (resultCode != Activity.RESULT_OK || data == null) emptyList() else
            data.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } } ?: listOfNotNull(data.data)
        // (null, not an empty list: nothing was chosen, and the page may ask again)
        back.onReceiveValue(uris.toTypedArray().takeIf { it.isNotEmpty() })
    }
}
