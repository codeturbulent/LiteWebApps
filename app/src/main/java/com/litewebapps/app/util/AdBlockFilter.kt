package com.litewebapps.app.util

import android.net.Uri
import android.util.LruCache
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Zero-dependency O(1) host-suffix ad & tracker blocker for WebView requests.
 */
object AdBlockFilter {
    private const val HOST_CACHE_SIZE = 4096

    private val hostDecisionCache = LruCache<String, Boolean>(HOST_CACHE_SIZE)
    private val cacheLock = Any()
    @Volatile
    private var cachedCustomHosts: Set<String> = emptySet()

    private val defaultBlockedDomains = hashSetOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "connect.facebook.net",
        "an.facebook.com",
        "ads.twitter.com",
        "ads-api.twitter.com",
        "analytics.twitter.com",
        "ads.linkedin.com",
        "snap.licdn.com",
        "adnxs.com",
        "advertising.com",
        "amazon-adsystem.com",
        "criteo.com",
        "criteo.net",
        "outbrain.com",
        "taboola.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "casalemedia.com",
        "scorecardresearch.com",
        "quantserve.com",
        "moatads.com",
        "chartbeat.com",
        "hotjar.com",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "amplitude.com",
        "branch.io",
        "adjust.com",
        "appsflyer.com",
        "unityads.unity3d.com",
        "applovin.com",
        "vungle.com",
        "mopub.com",
        "admob.com",
        "yieldmo.com",
        "smartadserver.com",
        "zemanta.com",
        "teads.tv",
        "bidswitch.net"
    )

    fun shouldBlock(uri: Uri, customBlockedHosts: Set<String>): Boolean {
        val rawHost = uri.host ?: return false
        val host = rawHost.lowercase(java.util.Locale.ROOT)
        val customHosts = syncCustomHosts(customBlockedHosts)

        hostDecisionCache.get(host)?.let { return it }

        var blocked = false
        var start = 0
        val hasCustom = customHosts.isNotEmpty()
        while (start < host.length) {
            val candidate = if (start == 0) host else host.substring(start)
            if (defaultBlockedDomains.contains(candidate) ||
                (hasCustom && customHosts.contains(candidate))
            ) {
                blocked = true
                break
            }
            val dot = host.indexOf('.', start)
            if (dot < 0 || dot + 1 >= host.length) break
            start = dot + 1
        }
        hostDecisionCache.put(host, blocked)
        return blocked
    }

    private fun syncCustomHosts(customBlockedHosts: Set<String>): Set<String> {
        if (customBlockedHosts === cachedCustomHosts) return cachedCustomHosts
        if (customBlockedHosts == cachedCustomHosts) {
            cachedCustomHosts = customBlockedHosts
            return cachedCustomHosts
        }
        synchronized(cacheLock) {
            if (customBlockedHosts != cachedCustomHosts) {
                cachedCustomHosts = customBlockedHosts.toSet()
                hostDecisionCache.evictAll()
            }
        }
        return cachedCustomHosts
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
}
