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
 * Lightweight multi-strategy favicon fetcher & disk/memory cache without external libraries.
 */
object FaviconManager {
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val LINK_TAG_REGEX = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ATTR_REL_REGEX = Regex("\\brel\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val ATTR_HREF_REGEX = Regex("\\bhref\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val ATTR_SIZES_REGEX = Regex("\\bsizes\\s*=\\s*[\"'](\\d+)x\\d+[\"']", RegexOption.IGNORE_CASE)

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
        fetchAndCacheAsync(context, app, onResult)
    }

    fun refreshIconAsync(context: Context, app: WebAppItem, onResult: (Bitmap?) -> Unit) {
        deleteIcon(context, app.id)
        fetchAndCacheAsync(context, app, onResult)
    }

    private fun fetchAndCacheAsync(context: Context, app: WebAppItem, onResult: (Bitmap?) -> Unit) {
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

    /**
     * Stores an icon received directly from WebView if no cached icon exists or if this one is higher-res.
     */
    fun saveIconIfBetter(context: Context, appId: String, icon: Bitmap): Boolean {
        if (icon.isRecycled || icon.width < 16 || icon.height < 16) return false
        val existing = getCachedIcon(context, appId)
        if (existing != null && existing.width >= icon.width && existing.height >= icon.height) {
            return false
        }
        val scaled = scaleDownIfNeeded(icon.copy(Bitmap.Config.ARGB_8888, false), 192)
        val appContext = context.applicationContext
        memoryCache.put(appId, scaled)
        executor.execute { saveBitmap(iconFile(appContext, appId), scaled) }
        return true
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
        val initialUri = try {
            URI(pageUrl)
        } catch (_: Exception) {
            return null
        }
        val host = initialUri.host ?: return null

        // 1. Parse <link rel="icon|apple-touch-icon"> from page <head>
        val candidates = linkedSetOf<String>()
        val (finalUrl, htmlHead) = fetchHtmlHead(pageUrl)
        val baseUri = try {
            URI(finalUrl ?: pageUrl)
        } catch (_: Exception) {
            initialUri
        }
        if (htmlHead != null) {
            candidates.addAll(extractIconLinks(baseUri, htmlHead))
        }

        // 2. Standard origin paths
        val scheme = baseUri.scheme ?: "https"
        val resolvedHost = baseUri.host ?: host
        val portPart = if (baseUri.port != -1 && baseUri.port != 80 && baseUri.port != 443) {
            ":${baseUri.port}"
        } else {
            ""
        }
        val origin = "$scheme://$resolvedHost$portPart"
        candidates.add("$origin/apple-touch-icon.png")
        candidates.add("$origin/apple-touch-icon-precomposed.png")
        candidates.add("$origin/favicon.png")
        candidates.add("$origin/favicon.ico")

        // 3. Fallback icon services when sites block direct scraping or serve SVG-only icons
        candidates.add("https://www.google.com/s2/favicons?domain=$resolvedHost&sz=128")
        candidates.add("https://icons.duckduckgo.com/ip3/$resolvedHost.ico")

        for (candidate in candidates) {
            val bmp = downloadBitmap(candidate)
            if (bmp != null && bmp.width >= 16 && bmp.height >= 16) {
                return scaleDownIfNeeded(bmp, 192)
            }
        }
        return null
    }

    private fun extractIconLinks(baseUri: URI, html: String): List<String> {
        data class Candidate(val url: String, val score: Int)

        val found = mutableListOf<Candidate>()
        for (match in LINK_TAG_REGEX.findAll(html)) {
            val tag = match.value
            val rel = ATTR_REL_REGEX.find(tag)?.groupValues?.getOrNull(1)?.lowercase() ?: continue
            val isIcon = rel.contains("apple-touch-icon") || rel == "icon" || rel == "shortcut icon"
            if (!isIcon) continue

            val href = ATTR_HREF_REGEX.find(tag)?.groupValues?.getOrNull(1)?.trim() ?: continue
            if (href.isEmpty() || href.startsWith("data:", ignoreCase = true)) continue
            if (href.substringBefore('?').endsWith(".svg", ignoreCase = true)) continue

            val resolved = try {
                baseUri.resolve(href).toString()
            } catch (_: Exception) {
                continue
            }
            val sizeScore = ATTR_SIZES_REGEX.find(tag)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 32
            val relBonus = if (rel.contains("apple-touch-icon")) 1000 else 0
            found.add(Candidate(resolved, relBonus + sizeScore))
        }
        return found.sortedByDescending { it.score }.map { it.url }
    }

    private fun fetchHtmlHead(urlStr: String): Pair<String?, String?> {
        val result = openWithRedirects(urlStr, "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
            ?: return null to null
        val (finalUrl, bytes) = result
        val headText = String(bytes, Charsets.UTF_8)
        val headEnd = headText.indexOf("</head>", ignoreCase = true)
        return finalUrl to if (headEnd > 0) headText.substring(0, headEnd + 7) else headText
    }

    private fun downloadBitmap(urlStr: String): Bitmap? {
        val result = openWithRedirects(urlStr, "image/png,image/webp,image/*,*/*;q=0.8") ?: return null
        val bytes = result.second
        return try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun openWithRedirects(
        startUrl: String,
        acceptHeader: String,
        maxBytes: Int = 512 * 1024
    ): Pair<String, ByteArray>? {
        var currentUrl = startUrl
        repeat(5) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", BROWSER_UA)
                    setRequestProperty("Accept", acceptHeader)
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    currentUrl = URI(currentUrl).resolve(loc).toString()
                    return@repeat
                }
                if (code in 200..299) {
                    conn.inputStream.use { input ->
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (total < maxBytes) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            total += read
                        }
                        return currentUrl to out.toByteArray()
                    }
                }
                return null
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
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
