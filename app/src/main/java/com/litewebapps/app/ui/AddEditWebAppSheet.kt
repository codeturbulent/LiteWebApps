package com.litewebapps.app.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.litewebapps.app.R
import com.litewebapps.app.data.ExternalLinkMode
import com.litewebapps.app.data.WebAppItem
import com.litewebapps.app.databinding.BottomSheetAddEditAppBinding
import java.util.UUID

/**
 * Material 3 Bottom Sheet for creating or customizing an isolated web app entry.
 */
object AddEditWebAppSheet {
    fun show(
        context: Context,
        existing: WebAppItem? = null,
        onSave: (WebAppItem) -> Unit
    ) {
        val dialog = BottomSheetDialog(context)
        val binding = BottomSheetAddEditAppBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true

        var selectedColor = existing?.accentColor ?: WebAppItem.DEFAULT_ACCENT_COLOR
        var selectedExternalMode = existing?.externalLinkMode ?: ExternalLinkMode.IN_APP

        if (existing != null) {
            binding.tvSheetTitle.setText(R.string.edit_app)
            binding.etName.setText(existing.name)
            binding.etUrl.setText(existing.url)
            binding.etCategory.setText(existing.category)
            binding.swFavorite.isChecked = existing.isFavorite
            binding.swIsolate.isChecked = existing.isolateEnvironment
            binding.swDesktopMode.isChecked = existing.desktopMode
            binding.swAdBlock.isChecked = existing.adBlockEnabled
            binding.swForceDark.isChecked = existing.forceDarkWeb
            binding.swImmersive.isChecked = existing.immersiveMode
            binding.swShowToolbar.isChecked = existing.showToolbar
            binding.swPullRefresh.isChecked = existing.pullToRefresh
            binding.sliderZoom.value = existing.textZoom.toFloat()
            binding.tvZoomLabel.text = "Text Zoom: ${existing.textZoom}%"
            binding.swJavaScript.isChecked = existing.javaScriptEnabled
            binding.swCameraMic.isChecked = existing.allowCameraMic
            binding.swLocation.isChecked = existing.allowLocation
            binding.swDownloads.isChecked = existing.allowDownloads
            binding.swPopups.isChecked = existing.allowPopups
            binding.swThirdPartyCookies.isChecked = existing.allowThirdPartyCookies
            binding.etCustomUa.setText(existing.customUserAgent)
            binding.etCustomCss.setText(existing.customCss)
            binding.etCustomJs.setText(existing.customJs)
        } else {
            binding.etCategory.setText("General")
        }

        binding.sliderZoom.addOnChangeListener { _, value, _ ->
            binding.tvZoomLabel.text = "Text Zoom: ${value.toInt()}%"
        }

        renderColorSwatches(context, binding.colorSwatchRow, selectedColor) { color ->
            selectedColor = color
        }

        // Long press on isolate toggle lets power users pick external link behavior cleanly
        val modeLabels = arrayOf(
            "Open all links inside app",
            "Ask when leaving domain",
            "Open outside links in default browser"
        )
        val btnExt = com.google.android.material.button.MaterialButton(
            context,
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = "External Links: ${modeLabels[selectedExternalMode.ordinal]}"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * context.resources.displayMetrics.density).toInt() }
            setOnClickListener {
                MaterialAlertDialogBuilder(context)
                    .setTitle("External Link Behavior")
                    .setSingleChoiceItems(modeLabels, selectedExternalMode.ordinal) { d, which ->
                        selectedExternalMode = ExternalLinkMode.entries[which]
                        text = "External Links: ${modeLabels[which]}"
                        d.dismiss()
                    }
                    .show()
            }
        }
        val parentLayout = binding.swThirdPartyCookies.parent as LinearLayout
        val idx = parentLayout.indexOfChild(binding.swThirdPartyCookies)
        parentLayout.addView(btnExt, idx + 1)

        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnSave.setOnClickListener {
            val rawUrl = binding.etUrl.text?.toString()?.trim().orEmpty()
            val normalizedUrl = WebAppItem.normalizeUrl(rawUrl)
            if (normalizedUrl.isBlank()) {
                binding.etUrl.error = "Enter a valid website URL"
                return@setOnClickListener
            }

            val rawName = binding.etName.text?.toString()?.trim().orEmpty()
            val fallbackName = try {
                java.net.URI(normalizedUrl).host?.removePrefix("www.") ?: "Web App"
            } catch (_: Exception) {
                "Web App"
            }
            val finalName = rawName.ifBlank { fallbackName }
            val category = binding.etCategory.text?.toString()?.trim().orEmpty().ifBlank { "General" }

            val id = existing?.id ?: UUID.randomUUID().toString()
            val profileName = existing?.profileName?.ifBlank { "app_$id" } ?: "app_$id"

            val result = WebAppItem(
                id = id,
                name = finalName,
                url = normalizedUrl,
                category = category,
                isFavorite = binding.swFavorite.isChecked,
                accentColor = selectedColor,
                profileName = profileName,
                isolateEnvironment = binding.swIsolate.isChecked,
                desktopMode = binding.swDesktopMode.isChecked,
                customUserAgent = binding.etCustomUa.text?.toString()?.trim().orEmpty(),
                javaScriptEnabled = binding.swJavaScript.isChecked,
                domStorageEnabled = binding.swJavaScript.isChecked,
                allowThirdPartyCookies = binding.swThirdPartyCookies.isChecked,
                allowPopups = binding.swPopups.isChecked,
                allowCameraMic = binding.swCameraMic.isChecked,
                allowLocation = binding.swLocation.isChecked,
                allowDownloads = binding.swDownloads.isChecked,
                adBlockEnabled = binding.swAdBlock.isChecked,
                forceDarkWeb = binding.swForceDark.isChecked,
                immersiveMode = binding.swImmersive.isChecked,
                showToolbar = binding.swShowToolbar.isChecked,
                pullToRefresh = binding.swPullRefresh.isChecked,
                externalLinkMode = selectedExternalMode,
                customCss = binding.etCustomCss.text?.toString()?.trim().orEmpty(),
                customJs = binding.etCustomJs.text?.toString()?.trim().orEmpty(),
                textZoom = binding.sliderZoom.value.toInt(),
                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                lastOpenedAt = existing?.lastOpenedAt ?: 0L
            )
            onSave(result)
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun renderColorSwatches(
        context: Context,
        container: LinearLayout,
        initialColor: Int,
        onSelected: (Int) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        val sizePx = (32 * density).toInt()
        val marginPx = (8 * density).toInt()
        var currentColor = initialColor

        fun rebuild() {
            container.removeAllViews()
            WebAppItem.ACCENT_PALETTE.forEach { color ->
                val swatch = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                        marginEnd = marginPx
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        if (color == currentColor) {
                            setStroke((3 * density).toInt(), 0xFF1D1B20.toInt())
                        }
                    }
                    setOnClickListener {
                        currentColor = color
                        onSelected(color)
                        rebuild()
                    }
                }
                container.addView(swatch)
            }
        }
        rebuild()
    }
}
