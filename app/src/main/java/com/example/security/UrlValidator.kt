package com.example.security

import com.example.model.SearchEngine
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

sealed interface ResolvedNavigation {
  data class LoadUrl(val url: String, val upgradedFromHttp: Boolean = false) : ResolvedNavigation
  data class BlockedScheme(val rawInput: String, val scheme: String) : ResolvedNavigation
  data object Empty : ResolvedNavigation
}

object UrlValidator {

  private val dangerousSchemes = setOf(
    "javascript", "data", "file", "content", "vbscript", "blob", "filesystem", "jar"
  )

  private val externalSchemes = setOf(
    "mailto", "tel", "sms", "smsto", "geo", "intent", "market"
  )

  private val trackingQueryKeys = setOf(
    "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
    "utm_id", "utm_source_platform", "utm_creative_format", "utm_marketing_tactic",
    "fbclid", "fbc", "fbp", "gclid", "gbraid", "wbraid", "dclid", "gad_source", "gclsrc",
    "_ga", "_gl", "msclkid", "twclid", "ttclid", "_tiktok", "mc_eid", "mc_cid",
    "igshid", "yclid", "ym_debug", "_hsenc", "_hsmi", "spm", "si", "s", "ref_src", "ref_url"
  )

  private val domainRegex = Regex(
    "^(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)+[a-zA-Z]{2,63}(?::\\d{1,5})?(?:/.*)?$"
  )

  private val ipv4Regex = Regex(
    "^(?:(?:25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(?:25[0-5]|2[0-4]\\d|[01]?\\d\\d?)(?::\\d{1,5})?(?:/.*)?$"
  )

  fun sanitizeControlChars(raw: String): String {
    val sb = StringBuilder(raw.length)
    for (ch in raw) {
      val code = ch.code
      val isControl = code < 0x20 || code == 0x7F
      val isBidiOrZeroWidth = (code in 0x200B..0x200F) || (code in 0x202A..0x202E) || (code in 0x2066..0x2069)
      if (!isControl && !isBidiOrZeroWidth) {
        sb.append(ch)
      }
    }
    return sb.toString().trim()
  }

  fun sanitizeDisplayText(raw: String?, maxLen: Int = 256): String {
    if (raw.isNullOrBlank()) return ""
    val cleaned = sanitizeControlChars(raw)
    return if (cleaned.length > maxLen) cleaned.take(maxLen) + "…" else cleaned
  }

  fun sanitizeFilename(raw: String?): String {
    val cleaned = sanitizeControlChars(raw ?: "")
      .replace("/", "_")
      .replace("\\", "_")
      .replace("..", "_")
      .replace(":", "_")
      .trim('.', ' ')
    if (cleaned.isBlank()) return "download.bin"
    return cleaned.take(120)
  }

  fun resolveInputToTarget(
    rawInput: String,
    searchEngine: SearchEngine,
    customTemplate: String,
    httpsOnly: Boolean
  ): ResolvedNavigation {
    val cleaned = sanitizeControlChars(rawInput)
    if (cleaned.isEmpty()) return ResolvedNavigation.Empty

    val lower = cleaned.lowercase()
    val colonIdx = lower.indexOf(':')
    if (colonIdx > 0 && !cleaned.substring(0, colonIdx).contains(' ')) {
      val scheme = lower.substring(0, colonIdx)
      if (scheme in dangerousSchemes) {
        return ResolvedNavigation.BlockedScheme(cleaned, scheme)
      }
      if (scheme == "http" || scheme == "https") {
        val normalized = if (httpsOnly && scheme == "http") {
          "https://" + cleaned.substring(7)
        } else {
          cleaned
        }
        val upgraded = httpsOnly && scheme == "http"
        return ResolvedNavigation.LoadUrl(stripTrackingParams(normalized), upgradedFromHttp = upgraded)
      }
      // Unknown scheme with whitespace-free prefix (e.g., about:config) -> block unless about:blank
      if (scheme == "about") {
        return if (lower == "about:blank") {
          ResolvedNavigation.LoadUrl("about:blank")
        } else {
          ResolvedNavigation.BlockedScheme(cleaned, scheme)
        }
      }
    }

    // Check if input looks like a domain or IPv4 or localhost without spaces
    val looksLikeHost = !cleaned.contains(' ') && (
      domainRegex.matches(cleaned) ||
        ipv4Regex.matches(cleaned) ||
        lower == "localhost" ||
        lower.startsWith("localhost:") ||
        lower.startsWith("localhost/")
      )

    if (looksLikeHost) {
      val scheme = if (lower.startsWith("localhost") || ipv4Regex.matches(cleaned)) {
        if (httpsOnly) "https://" else "http://"
      } else {
        "https://"
      }
      return ResolvedNavigation.LoadUrl(stripTrackingParams("$scheme$cleaned"))
    }

    // Otherwise treat as a search query
    val encodedQuery = URLEncoder.encode(cleaned, StandardCharsets.UTF_8.name())
    val template = if (searchEngine == SearchEngine.CUSTOM && isValidCustomSearchTemplate(customTemplate)) {
      customTemplate
    } else if (searchEngine == SearchEngine.CUSTOM) {
      SearchEngine.DUCKDUCKGO.queryTemplate
    } else {
      searchEngine.queryTemplate
    }
    return ResolvedNavigation.LoadUrl(template.replace("%s", encodedQuery))
  }

  fun isValidCustomSearchTemplate(template: String): Boolean {
    val cleaned = sanitizeControlChars(template)
    return cleaned.startsWith("https://", ignoreCase = true) && cleaned.contains("%s")
  }

  fun isSafeWebUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val lower = sanitizeControlChars(url).lowercase()
    return lower.startsWith("https://") || lower.startsWith("http://") || lower == "about:blank"
  }

  fun isHttpUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return sanitizeControlChars(url).lowercase().startsWith("http://")
  }

  fun isHttpsUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    return sanitizeControlChars(url).lowercase().startsWith("https://")
  }

  fun isExternalAppScheme(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val lower = sanitizeControlChars(url).lowercase()
    val colonIdx = lower.indexOf(':')
    if (colonIdx <= 0) return false
    return lower.substring(0, colonIdx) in externalSchemes
  }

  fun extractScheme(url: String?): String {
    if (url.isNullOrBlank()) return ""
    val lower = sanitizeControlChars(url).lowercase()
    val idx = lower.indexOf(':')
    return if (idx > 0) lower.substring(0, idx) else ""
  }

  fun extractHost(url: String?): String {
    if (url.isNullOrBlank()) return ""
    return try {
      val uri = URI(sanitizeControlChars(url))
      uri.host?.lowercase() ?: ""
    } catch (_: Throwable) {
      ""
    }
  }

  fun extractOrigin(url: String?): String {
    if (url.isNullOrBlank()) return ""
    return try {
      val uri = URI(sanitizeControlChars(url))
      val scheme = uri.scheme?.lowercase() ?: return ""
      val host = uri.host?.lowercase() ?: return ""
      if (uri.port != -1) "$scheme://$host:${uri.port}" else "$scheme://$host"
    } catch (_: Throwable) {
      ""
    }
  }

  fun resolveRelativeUrl(baseUrl: String?, target: String?): String {
    if (target.isNullOrBlank()) return ""
    val trimmed = sanitizeControlChars(target).trim()
    if (trimmed.startsWith("http://", ignoreCase = true) ||
      trimmed.startsWith("https://", ignoreCase = true) ||
      trimmed == "about:blank"
    ) {
      return trimmed
    }
    if (baseUrl.isNullOrBlank() ||
      (!baseUrl.startsWith("http://", ignoreCase = true) && !baseUrl.startsWith("https://", ignoreCase = true))
    ) {
      return trimmed
    }
    if (trimmed.startsWith("?")) {
      val baseWithoutQuery = baseUrl.substringBefore("?").substringBefore("#")
      return "$baseWithoutQuery$trimmed"
    }
    if (trimmed.startsWith("#")) {
      val baseWithoutHash = baseUrl.substringBefore("#")
      return "$baseWithoutHash$trimmed"
    }
    return try {
      val baseUri = URI(sanitizeControlChars(baseUrl).trim())
      baseUri.resolve(trimmed).toString()
    } catch (_: Throwable) {
      try {
        java.net.URL(java.net.URL(baseUrl.trim()), trimmed).toString()
      } catch (_: Throwable) {
        trimmed
      }
    }
  }

  fun stripTrackingParams(url: String): String {
    return try {
      val uri = URI(url)
      val rawQuery = uri.rawQuery ?: return url
      val keptParams = rawQuery.split("&").filter { param ->
        if (param.isEmpty()) return@filter false
        val key = param.substringBefore("=").lowercase()
        key !in trackingQueryKeys
      }
      val newQuery = if (keptParams.isEmpty()) null else keptParams.joinToString("&")
      val base = url.substringBefore('?').substringBefore('#')
      val fragment = if (url.contains('#')) "#" + url.substringAfter('#') else ""
      if (newQuery != null) "$base?$newQuery$fragment" else "$base$fragment"
    } catch (_: Throwable) {
      url
    }
  }

  fun isSearchEngineUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val host = extractHost(url)
    if (host.isEmpty()) return false
    val lowerUrl = url.lowercase()
    return host == "duckduckgo.com" || host.endsWith(".duckduckgo.com") ||
      host == "startpage.com" || host.endsWith(".startpage.com") ||
      host == "qwant.com" || host.endsWith(".qwant.com") ||
      host == "search.brave.com" ||
      host == "bing.com" || host.endsWith(".bing.com") ||
      host == "search.yahoo.com" ||
      host == "ecosia.org" || host.endsWith(".ecosia.org") ||
      host == "kagi.com" ||
      ((host == "google.com" || host.startsWith("www.google.") || host.startsWith("google.")) &&
        (lowerUrl.contains("/search") || lowerUrl.contains("?q=") || lowerUrl.contains("&q="))) ||
      ((host == "yandex.com" || host == "yandex.ru" || host.endsWith(".yandex.com") || host.endsWith(".yandex.ru")) &&
        lowerUrl.contains("/search"))
  }

  fun toDesktopUrl(url: String): String {
    if (!isSafeWebUrl(url) || url == "about:blank") return url
    return try {
      val uri = URI(sanitizeControlChars(url).trim())
      val host = uri.host?.lowercase() ?: return url
      val newHost = when {
        host.contains(".m.wikipedia.org") -> host.replace(".m.wikipedia.org", ".wikipedia.org")
        host == "m.youtube.com" -> "www.youtube.com"
        host == "m.facebook.com" || host == "mbasic.facebook.com" -> "www.facebook.com"
        host == "mobile.twitter.com" || host == "mobile.x.com" -> "x.com"
        host == "m.reddit.com" -> "www.reddit.com"
        host == "m.imdb.com" -> "www.imdb.com"
        host.startsWith("mobile.") && host.count { it == '.' } >= 2 -> "www." + host.removePrefix("mobile.")
        host.startsWith("m.") && host.count { it == '.' } >= 2 -> "www." + host.removePrefix("m.")
        else -> host
      }
      if (newHost == host) return url
      val schemePrefix = "${uri.scheme}://"
      val afterScheme = url.substringAfter("://", "")
      if (afterScheme.isEmpty()) return url
      val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
      val rest = if (authorityEnd >= 0) afterScheme.substring(authorityEnd) else ""
      val portPart = if (uri.port != -1) ":${uri.port}" else ""
      "$schemePrefix$newHost$portPart$rest"
    } catch (_: Throwable) {
      url
    }
  }

  /**
   * Resolves the effective target for a tap/long-press on a link or picture-link.
   * Strictly prioritizes the actual webpage link (DOM anchor / native href / pure anchor extra)
   * over the embedded picture src so tapping a linked image opens the link rather than the image.
   * Returns Triple(resolvedUrl, isImageOnly, optionalImageUrl).
   */
  fun resolveLinkOverImageTarget(
    baseUrl: String?,
    domLink: String?,
    nativeHref: String?,
    anchorExtra: String?,
    domImage: String?,
    nativeSrc: String?,
    imageExtra: String?
  ): Triple<String, Boolean, String?>? {
    fun validSafe(raw: String?): String? {
      if (raw.isNullOrBlank()) return null
      val resolved = resolveRelativeUrl(baseUrl, raw)
      return resolved.takeIf { it.isNotBlank() && isSafeWebUrl(it) && it != "about:blank" }
    }

    val resolvedLink = validSafe(domLink) ?: validSafe(nativeHref) ?: validSafe(anchorExtra)
    val resolvedImg = validSafe(domImage) ?: validSafe(nativeSrc) ?: validSafe(imageExtra)

    return when {
      resolvedLink != null -> Triple(resolvedLink, false, resolvedImg?.takeIf { it != resolvedLink })
      resolvedImg != null -> Triple(resolvedImg, true, resolvedImg)
      else -> null
    }
  }

  /**
   * Returns the main website name from [url] (e.g. "https://m.youtube.com/watch?v=1" -> "Youtube")
   * for compact homepage bookmark tiles, falling back to [extractWebsiteDisplayName] if needed.
   */
  fun extractMainWebsiteName(url: String, fallbackTitle: String? = null): String {
    val host = extractHost(url)
      .removePrefix("www.")
      .removePrefix("m.")
      .removePrefix("mobile.")
      .trim()
    if (host.isEmpty()) return extractWebsiteDisplayName(fallbackTitle, url)
    val parts = host.split('.').filter { it.isNotBlank() }
    val core = when {
      parts.size >= 3 && parts[parts.lastIndex - 1].length <= 3 && parts.last().length <= 3 ->
        parts[parts.lastIndex - 2]
      parts.size >= 2 -> parts[parts.lastIndex - 1]
      else -> parts.firstOrNull().orEmpty()
    }
    if (core.isEmpty()) return extractWebsiteDisplayName(fallbackTitle, url)
    return core.replace('-', ' ').split(' ')
      .filter { it.isNotBlank() }
      .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
  }

  /**
   * Returns a clean human-friendly website name for Bookmarks (never showing raw https:// URLs or paths).
   */
  fun extractWebsiteDisplayName(title: String?, url: String): String {
    val cleanTitle = sanitizeDisplayText(title, 60).trim()
    val looksLikeRawUrl = cleanTitle.isEmpty() ||
      cleanTitle.startsWith("http://", ignoreCase = true) ||
      cleanTitle.startsWith("https://", ignoreCase = true) ||
      cleanTitle.startsWith("www.", ignoreCase = true) ||
      (!cleanTitle.contains(' ') && cleanTitle.contains('.') && cleanTitle.contains('/'))
    if (!looksLikeRawUrl) {
      return cleanTitle
    }
    val host = extractHost(url)
      .removePrefix("www.")
      .removePrefix("m.")
      .removePrefix("mobile.")
      .trim()
    if (host.isEmpty()) return cleanTitle.ifEmpty { "Website" }
    val parts = host.split('.').filter { it.isNotBlank() }
    val core = when {
      parts.size >= 3 && parts[parts.lastIndex - 1].length <= 3 && parts.last().length <= 3 ->
        parts[parts.lastIndex - 2]
      parts.size >= 2 -> parts[parts.lastIndex - 1]
      else -> parts.firstOrNull().orEmpty()
    }
    if (core.isEmpty()) return host
    return core.replace('-', ' ').split(' ')
      .filter { it.isNotBlank() }
      .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
  }
}
