package com.litewebapps.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.litewebapps.app.data.WebAppItem
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.Executors

/**
 * Lightweight favicon fetcher & disk/memory cache without external image libraries.
 */
object FaviconManager {
    private val memoryCache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val executor = Executors.newFixedThreadPool(2)
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun iconFile(context: Context, appId: String): File {
        val dir = File(context.filesDir, "favicons")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$appId.png")
    }

    fun getCachedIcon(context: Context, appId: String): Bitmap? {
        memoryCache.get(appId)?.let { return it }
        val file = iconFile(context, appId)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)?.also {
            memoryCache.put(appId, it)
        }
    }

    fun loadIconAsync(context: Context, app: WebAppItem, onResult: (Bitmap?) -> Unit) {
        getCachedIcon(context, app.id)?.let {
            onResult(it)
            return
        }
        val appContext = context.applicationContext
        executor.execute {
            val fetched = fetchSiteIcon(app.normalizedUrl())
            if (fetched != null) {
                saveBitmap(iconFile(appContext, app.id), fetched)
                memoryCache.put(app.id, fetched)
            }
            mainHandler.post { onResult(fetched) }
        }
    }

    fun deleteIcon(context: Context, appId: String) {
        memoryCache.remove(appId)
        iconFile(context, appId).delete()
    }

    fun createMonogramIcon(name: String, accentColor: Int, sizePx: Int = 192): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val radius = sizePx * 0.24f
        canvas.drawRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), radius, radius, bgPaint)

        val letter = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "W"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = sizePx * 0.46f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val yPos = (canvas.height / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(letter, canvas.width / 2f, yPos, textPaint)
        return bitmap
    }

    private fun fetchSiteIcon(pageUrl: String): Bitmap? {
        val uri = try {
            URI(pageUrl)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme ?: "https"
        val host = uri.host ?: return null
        val portPart = if (uri.port != -1 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
        val origin = "$scheme://$host$portPart"

        val candidates = listOf(
            "$origin/apple-touch-icon.png",
            "$origin/apple-touch-icon-precomposed.png",
            "$origin/favicon.png",
            "$origin/favicon.ico"
        )
        for (candidate in candidates) {
            val bmp = downloadBitmap(candidate)
            if (bmp != null && bmp.width >= 16 && bmp.height >= 16) {
                return scaleDownIfNeeded(bmp, 192)
            }
        }
        return null
    }

    private fun downloadBitmap(urlStr: String): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { input ->
                    val bytes = input.readBytes()
                    if (bytes.size > 512 * 1024) return null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun scaleDownIfNeeded(bmp: Bitmap, maxSize: Int): Bitmap {
        if (bmp.width <= maxSize && bmp.height <= maxSize) return bmp
        val ratio = minOf(maxSize.toFloat() / bmp.width, maxSize.toFloat() / bmp.height)
        val w = (bmp.width * ratio).toInt().coerceAtLeast(1)
        val h = (bmp.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, w, h, true)
    }

    private fun saveBitmap(file: File, bmp: Bitmap) {
        try {
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
        } catch (_: Exception) {
            file.delete()
        }
    }
}
