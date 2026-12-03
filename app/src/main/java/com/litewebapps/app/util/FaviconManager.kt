package com.litewebapps.app.util

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import com.litewebapps.app.data.IconMode
import com.litewebapps.app.data.WebAppItem
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Lightweight icon manager supporting website favicons, monogram badges, and custom SVG uploads.
 */
object FaviconManager {
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private const val NEGATIVE_CACHE_TTL_MS = 5 * 60 * 1000L

    private val LINK_TAG_REGEX = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ATTR_REL_REGEX = Regex("\\brel\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val ATTR_HREF_REGEX = Regex("\\bhref\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val ATTR_SIZES_REGEX = Regex("\\bsizes\\s*=\\s*[\"'](\\d+)x\\d+[\"']", RegexOption.IGNORE_CASE)

    private val memoryCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val failedFetches = ConcurrentHashMap<String, Long>()
    private val inFlightLock = Any()
    private val inFlightCallbacks = HashMap<String, MutableList<(Bitmap?) -> Unit>>()
    private val inFlightSvgCallbacks = HashMap<String, MutableList<(Bitmap?) -> Unit>>()

    private fun iconFile(context: Context, key: String): File {
        val dir = File(context.applicationContext.filesDir, "favicons")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$key.png")
    }

    private fun iconFileReadOnly(context: Context, key: String): File =
        File(File(context.applicationContext.filesDir, "favicons"), "$key.png")

    fun getCachedIcon(context: Context, appId: String): Bitmap? =
        getCachedByKey(context, appId)

    fun getCachedCustomSvgIcon(context: Context, appId: String): Bitmap? =
        getCachedByKey(context, "svg_$appId")

    private fun getCachedByKey(context: Context, key: String): Bitmap? {
        memoryCache.get(key)?.let { return it }
        val file = iconFileReadOnly(context, key)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)?.also {
            memoryCache.put(key, it)
        }
    }

    fun isDisplayIconInMemory(app: WebAppItem): Boolean = when (app.iconMode) {
        IconMode.MONOGRAM -> true
        IconMode.CUSTOM_SVG -> memoryCache.get("svg_${app.id}") != null
        IconMode.FAVICON -> memoryCache.get(app.id) != null
    }

    /**
     * Returns the best immediately available icon from memory cache without blocking on disk I/O.
     */
    fun getDisplayIconOrFallback(context: Context, app: WebAppItem): Bitmap {
        val label = app.customIconText.ifBlank { app.name }
        return when (app.iconMode) {
            IconMode.MONOGRAM -> createMonogramIcon(label, app.accentColor)
            IconMode.CUSTOM_SVG -> memoryCache.get("svg_${app.id}") ?: createMonogramIcon(label, app.accentColor)
            IconMode.FAVICON -> memoryCache.get(app.id) ?: createMonogramIcon(label, app.accentColor)
        }
    }

    /**
     * Loads or renders the configured icon asynchronously for catalog/launcher display.
     */
    fun loadDisplayIconAsync(context: Context, app: WebAppItem, onResult: (Bitmap?) -> Unit) {
        val appContext = context.applicationContext
        when (app.iconMode) {
            IconMode.MONOGRAM -> {
                val label = app.customIconText.ifBlank { app.name }
                onResult(createMonogramIcon(label, app.accentColor))
            }
            IconMode.CUSTOM_SVG -> {
                memoryCache.get("svg_${app.id}")?.let {
                    onResult(it)
                    return
                }
                executor.execute {
                    val diskCached = getCachedByKey(appContext, "svg_${app.id}")
                    if (diskCached != null) {
                        mainHandler.post { onResult(diskCached) }
                        return@execute
                    }
                    val activity = context as? Activity
                    if (activity != null && app.customSvg.isNotBlank()) {
                        mainHandler.post {
                            renderSvgToCacheAsync(activity, app.id, app.customSvg, onResult)
                        }
                    } else {
                        mainHandler.post { onResult(null) }
                    }
                }
            }
            IconMode.FAVICON -> loadIconAsync(context, app, onResult)
        }
    }

    fun loadIconAsync(context: Context, app: WebAppItem, onResult: (Bitmap?) -> Unit) {
        memoryCache.get(app.id)?.let {
            onResult(it)
            return
        }
        val appContext = context.applicationContext
        val shouldStart = synchronized(inFlightLock) {
            val list = inFlightCallbacks[app.id]
            if (list != null) {
                list.add(onResult)
                false
            } else {
                inFlightCallbacks[app.id] = mutableListOf(onResult)
                true
            }
        }
        if (!shouldStart) return

        executor.execute {
            var result: Bitmap? = getCachedByKey(appContext, app.id)
            if (result == null) {
                val failedAt = failedFetches[app.id]
                val recentlyFailed = failedAt != null &&
                    (System.currentTimeMillis() - failedAt) < NEGATIVE_CACHE_TTL_MS
                if (!recentlyFailed) {
                    result = fetchSiteIcon(app.normalizedUrl())
                    if (result != null) {
                        failedFetches.remove(app.id)
                        saveBitmap(iconFile(appContext, app.id), result)
                        memoryCache.put(app.id, result)
                    } else {
                        failedFetches[app.id] = System.currentTimeMillis()
                    }
                }
            }
            dispatchCallbacks(inFlightCallbacks, app.id, result)
        }
    }

    fun refreshIconAsync(context: Context, app: WebAppItem, onResult: (Bitmap?) -> Unit) {
        deleteIcon(context, app.id)
        failedFetches.remove(app.id)
        val appContext = context.applicationContext
        val shouldStart = synchronized(inFlightLock) {
            val list = inFlightCallbacks[app.id]
            if (list != null) {
                list.add(onResult)
                false
            } else {
                inFlightCallbacks[app.id] = mutableListOf(onResult)
                true
            }
        }
        if (!shouldStart) return

        executor.execute {
            val fetched = fetchSiteIcon(app.normalizedUrl())
            if (fetched != null) {
                saveBitmap(iconFile(appContext, app.id), fetched)
                memoryCache.put(app.id, fetched)
            } else {
                failedFetches[app.id] = System.currentTimeMillis()
            }
            dispatchCallbacks(inFlightCallbacks, app.id, fetched)
        }
    }

    private fun dispatchCallbacks(
        map: HashMap<String, MutableList<(Bitmap?) -> Unit>>,
        key: String,
        bmp: Bitmap?
    ) {
        val callbacks = synchronized(inFlightLock) { map.remove(key) } ?: return
        mainHandler.post {
            for (cb in callbacks) cb(bmp)
        }
    }

    /**
     * Renders an uploaded SVG string offscreen via Chromium WebView (0 extra APK deps) and caches as PNG.
     */
    fun renderSvgToCacheAsync(
        activity: Activity,
        appId: String,
        svgContent: String,
        onResult: (Bitmap?) -> Unit
    ) {
        val rootView = activity.findViewById<ViewGroup>(android.R.id.content)
        if (rootView == null || activity.isFinishing || activity.isDestroyed) {
            onResult(null)
            return
        }
        val svgKey = "svg_$appId"
        val shouldStart = synchronized(inFlightLock) {
            val list = inFlightSvgCallbacks[svgKey]
            if (list != null) {
                list.add(onResult)
                false
            } else {
                inFlightSvgCallbacks[svgKey] = mutableListOf(onResult)
                true
            }
        }
        if (!shouldStart) return

        val sizePx = 192
        val b64 = Base64.encodeToString(svgContent.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width,initial-scale=1.0">
            <style>
            html,body{margin:0;padding:0;width:100%;height:100%;background:transparent;display:flex;align-items:center;justify-content:center;overflow:hidden;}
            img{width:86%;height:86%;object-fit:contain;display:block;}
            </style>
            </head>
            <body><img src="data:image/svg+xml;base64,$b64" /></body>
            </html>
        """.trimIndent()

        mainHandler.post {
            if (activity.isFinishing || activity.isDestroyed) {
                dispatchCallbacks(inFlightSvgCallbacks, svgKey, null)
                return@post
            }
            val webView = WebView(activity).apply {
                alpha = 0f
                setBackgroundColor(Color.TRANSPARENT)
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                layoutParams = ViewGroup.LayoutParams(sizePx, sizePx)
            }
            rootView.addView(webView)
            webView.measure(
                View.MeasureSpec.makeMeasureSpec(sizePx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(sizePx, View.MeasureSpec.EXACTLY)
            )
            webView.layout(0, 0, sizePx, sizePx)

            var completed = false
            fun finishRender() {
                if (completed) return
                completed = true
                val bmp = try {
                    Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).also {
                        val canvas = Canvas(it)
                        webView.draw(canvas)
                    }
                } catch (_: Exception) {
                    null
                }
                rootView.removeView(webView)
                webView.destroy()

                if (bmp != null) {
                    val appContext = activity.applicationContext
                    memoryCache.put(svgKey, bmp)
                    executor.execute { saveBitmap(iconFile(appContext, svgKey), bmp) }
                }
                dispatchCallbacks(inFlightSvgCallbacks, svgKey, bmp)
            }

            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    webView.postVisualStateCallback(1L, object : WebView.VisualStateCallback() {
                        override fun onComplete(requestId: Long) {
                            mainHandler.postDelayed({ finishRender() }, 40)
                        }
                    })
                }
            }
            // Safety timeout if visual callback does not fire
            mainHandler.postDelayed({ finishRender() }, 2000)
            webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        }
    }

    /**
     * Stores an icon received directly from WebView asynchronously if no cached icon exists
     * or if this one is higher-res, invoking [onUpdated] on the main thread when replaced.
     */
    fun saveIconIfBetterAsync(
        context: Context,
        appId: String,
        icon: Bitmap,
        onUpdated: () -> Unit = {}
    ) {
        if (icon.isRecycled || icon.width < 16 || icon.height < 16) return
        val memExisting = memoryCache.get(appId)
        if (memExisting != null && memExisting.width >= icon.width && memExisting.height >= icon.height) {
            return
        }
        val copy = try {
            icon.copy(Bitmap.Config.ARGB_8888, false)
        } catch (_: Exception) {
            return
        }
        val appContext = context.applicationContext
        executor.execute {
            val existing = getCachedByKey(appContext, appId)
            if (existing != null && existing.width >= copy.width && existing.height >= copy.height) {
                if (copy != existing) copy.recycle()
                return@execute
            }
            val scaled = scaleDownIfNeeded(copy, 192)
            failedFetches.remove(appId)
            memoryCache.put(appId, scaled)
            saveBitmap(iconFile(appContext, appId), scaled)
            mainHandler.post { onUpdated() }
        }
    }

    fun deleteIcon(context: Context, appId: String) {
        failedFetches.remove(appId)
        memoryCache.remove(appId)
        iconFileReadOnly(context, appId).delete()
        memoryCache.remove("svg_$appId")
        iconFileReadOnly(context, "svg_$appId").delete()
    }

    fun createMonogramIcon(nameOrLetters: String, accentColor: Int, sizePx: Int = 192): Bitmap {
        val cleaned = nameOrLetters.trim()
        val label = when {
            cleaned.isEmpty() -> "W"
            cleaned.length <= 2 -> cleaned.uppercase()
            else -> cleaned.first().uppercaseChar().toString()
        }
        val cacheKey = "mono_${label}_${accentColor}_$sizePx"
        memoryCache.get(cacheKey)?.let { return it }

        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val radius = sizePx * 0.24f
        canvas.drawRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), radius, radius, bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (label.length == 2) sizePx * 0.36f else sizePx * 0.46f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val yPos = (canvas.height / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(label, canvas.width / 2f, yPos, textPaint)
        memoryCache.put(cacheKey, bitmap)
        return bitmap
    }

    private fun fetchSiteIcon(pageUrl: String): Bitmap? {
        val initialUri = try {
            URI(pageUrl)
        } catch (_: Exception) {
            return null
        }
        val host = initialUri.host ?: return null

        val candidates = linkedSetOf<String>()
        val (finalUrl, htmlHead) = fetchHtmlHead(pageUrl)
        val baseUri = try {
            URI(finalUrl ?: pageUrl)
        } catch (_: Exception) {
            initialUri
        }
        if (htmlHead != null) {
            candidates.addAll(extractIconLinks(baseUri, htmlHead))
            candidates.addAll(extractManifestIcons(baseUri, htmlHead))
        }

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

    private fun extractManifestIcons(baseUri: URI, html: String): List<String> {
        val manifestHref = LINK_TAG_REGEX.findAll(html).firstNotNullOfOrNull { match ->
            val tag = match.value
            val rel = ATTR_REL_REGEX.find(tag)?.groupValues?.getOrNull(1)?.lowercase()
            if (rel == "manifest") ATTR_HREF_REGEX.find(tag)?.groupValues?.getOrNull(1)?.trim() else null
        } ?: return emptyList()

        val manifestUrl = try {
            baseUri.resolve(manifestHref).toString()
        } catch (_: Exception) {
            return emptyList()
        }
        val (_, jsonBytes) = openWithRedirects(
            manifestUrl,
            "application/manifest+json,application/json,*/*;q=0.8",
            maxBytes = 128 * 1024
        ) ?: return emptyList()

        return try {
            val manifestUri = URI(manifestUrl)
            val root = org.json.JSONObject(String(jsonBytes, Charsets.UTF_8))
            val icons = root.optJSONArray("icons") ?: return emptyList()
            val scored = mutableListOf<Pair<String, Int>>()
            for (i in 0 until icons.length()) {
                val obj = icons.optJSONObject(i) ?: continue
                val src = obj.optString("src").trim()
                if (src.isEmpty() || src.substringBefore('?').endsWith(".svg", ignoreCase = true)) continue
                val resolved = runCatching { manifestUri.resolve(src).toString() }.getOrNull() ?: continue
                val sizes = obj.optString("sizes")
                val sizeVal = Regex("(\\d+)x\\d+").find(sizes)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 64
                scored.add(resolved to sizeVal)
            }
            scored.sortedByDescending { it.second }.map { it.first }
        } catch (_: Exception) {
            emptyList()
        }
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
                    connectTimeout = 3500
                    readTimeout = 3500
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
