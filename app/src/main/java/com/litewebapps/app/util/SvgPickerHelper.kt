package com.litewebapps.app.util

import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Registers an OpenDocument picker for selecting local .svg icon files safely.
 */
class SvgPickerHelper(private val activity: ComponentActivity) {
    private var pendingCallback: ((String) -> Unit)? = null

    private val launcher = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val callback = pendingCallback
        pendingCallback = null
        if (uri == null || callback == null) return@registerForActivityResult
        try {
            val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes == null || bytes.isEmpty()) {
                Toast.makeText(activity, "Empty file selected", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            if (bytes.size > MAX_SVG_BYTES) {
                Toast.makeText(activity, "SVG file too large (max 256 KB)", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            val text = String(bytes, Charsets.UTF_8).trim()
            if (!text.contains("<svg", ignoreCase = true)) {
                Toast.makeText(activity, "Please select a valid .svg file", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            callback(text)
        } catch (e: Exception) {
            Toast.makeText(activity, "Could not read SVG: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun pickSvg(onSelected: (String) -> Unit) {
        pendingCallback = onSelected
        launcher.launch(arrayOf("image/svg+xml", "text/xml", "application/xml", "*/*"))
    }

    companion object {
        private const val MAX_SVG_BYTES = 256 * 1024
    }
}
