package dev.silly.flight

import android.app.Activity
import android.content.Intent
import android.net.Uri

/** Read both result forms; providers may use ClipData even for one selected file. */
object FilePickerResult {
    fun parse(resultCode: Int, intent: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || intent == null) return null
        val selected = linkedSetOf<Uri>()
        intent.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index).uri?.let(selected::add)
            }
        }
        // A provider can set both fields. ClipData carries the full selection.
        if (selected.isEmpty()) intent.data?.let(selected::add)
        return selected.takeIf { it.isNotEmpty() }?.toTypedArray()
    }
}
