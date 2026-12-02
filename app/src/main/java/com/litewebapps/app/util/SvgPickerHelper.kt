package com.litewebapps.app.util

import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Registers an OpenDocument picker for selecting local .svg icons or .css theme files safely.
 */
class SvgPickerHelper(private val activity: ComponentActivity) {
    private enum class PickKind { SVG, CSS }

    private var pendingKind: PickKind = PickKind.SVG
    private var pendingCallback: ((String) -> Unit)? = null

    private val launcher = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val callback = pendingCallback
        val kind = pendingKind
        pendingCallback = null
        if (uri == null || callback == null) return@registerForActivityResult
        try {
            val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes == null || bytes.isEmpty()) {
                Toast.makeText(activity, "Empty file selected", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            val maxBytes = if (kind == PickKind.SVG) MAX_SVG_BYTES else MAX_CSS_BYTES
            if (bytes.size > maxBytes) {
                Toast.makeText(activity, "File too large (max ${maxBytes / 1024} KB)", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            val text = String(bytes, Charsets.UTF_8).trim()
            if (kind == PickKind.SVG && !text.contains("<svg", ignoreCase = true)) {
                Toast.makeText(activity, "Please select a valid .svg file", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            callback(text)
        } catch (e: Exception) {
            Toast.makeText(activity, "Could not read file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun pickSvg(onSelected: (String) -> Unit) {
        pendingKind = PickKind.SVG
        pendingCallback = onSelected
        launcher.launch(arrayOf("image/svg+xml", "text/xml", "application/xml", "*/*"))
    }

    fun pickCss(onSelected: (String) -> Unit) {
        pendingKind = PickKind.CSS
        pendingCallback = onSelected
        launcher.launch(arrayOf("text/css", "text/plain", "*/*"))
    }

    companion object {
        private const val MAX_SVG_BYTES = 256 * 1024
        private const val MAX_CSS_BYTES = 512 * 1024
    }
}
