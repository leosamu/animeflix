package com.animeflix.data

import java.net.URI

/** Exact origins allowed to report a stream from the selected provider embed. */
object ProviderOrigins {
    fun forEmbed(url: String): Set<String> = runCatching {
        val uri = URI(url)
        if (uri.scheme != "https" || uri.userInfo != null || uri.port !in listOf(-1, 443)) return emptySet()
        when (uri.host) {
            "voe.sx" -> setOf("https://voe.sx", "https://susanexpectcare.com", "https://loritrainingstate.com")
            "player.zilla-networks.com" -> setOf("https://player.zilla-networks.com")
            "animeav1.uns.bio" -> setOf("https://animeav1.uns.bio", "https://turboembed.com")
            "byselapuix.com" -> setOf("https://byselapuix.com", "https://n1mwq.org")
            else -> emptySet()
        }
    }.getOrDefault(emptySet())
}
