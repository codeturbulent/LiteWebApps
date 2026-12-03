package com.litewebapps.app.util

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Zero-dependency O(1) host-suffix ad & tracker blocker for WebView requests.
 */
object AdBlockFilter {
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
        var start = 0
        val hasCustom = customBlockedHosts.isNotEmpty()
        while (start < host.length) {
            val candidate = if (start == 0) host else host.substring(start)
            if (defaultBlockedDomains.contains(candidate) ||
                (hasCustom && customBlockedHosts.contains(candidate))
            ) {
                return true
            }
            val dot = host.indexOf('.', start)
            if (dot < 0 || dot + 1 >= host.length) break
            start = dot + 1
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
}
