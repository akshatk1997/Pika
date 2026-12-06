package com.example.model

enum class SecurityState {
  HOME,
  SECURE_HTTPS,
  INSECURE_HTTP,
  PRIVATE,
  ERROR
}

enum class PageErrorType {
  OFFLINE,
  DNS_FAILURE,
  CERTIFICATE_ERROR,
  BLOCKED,
  GENERIC
}

data class PageError(
  val type: PageErrorType,
  val failingUrl: String,
  val host: String,
  val reason: String,
  val certificateDetail: String? = null,
  val upgradedFromHttpUrl: String? = null
)

data class HttpWarningState(
  val originalUrl: String,
  val host: String,
  val upgradeAttemptFailed: Boolean
)

data class ExternalLinkPrompt(
  val url: String,
  val scheme: String,
  val targetSummary: String
)

enum class WebPermissionKind {
  LOCATION,
  CAMERA_MIC,
  PROTECTED_MEDIA,
  POPUP,
  FULLSCREEN,
  CLIPBOARD
}

data class WebPermissionPrompt(
  val id: String,
  val origin: String,
  val kind: WebPermissionKind,
  val detail: String
)

data class LinkContextTarget(
  val url: String,
  val isImage: Boolean,
  val imageUrl: String? = null
)

data class ClearDataOptions(
  val clearHistory: Boolean = true,
  val clearCookies: Boolean = true,
  val clearCache: Boolean = true,
  val clearSitePermissions: Boolean = false
)

enum class UserAgentMode(val id: String, val label: String) {
  MOBILE("mobile", "Mobile"),
  DESKTOP("desktop", "Desktop"),
  IPHONE("iphone", "iPhone");

  companion object {
    fun fromId(id: String): UserAgentMode = entries.firstOrNull { it.id == id } ?: MOBILE
  }
}

data class TabInfo(
  val id: String,
  val title: String = "New Tab",
  val url: String = "",
  val isPrivate: Boolean = false,
  val userAgentMode: UserAgentMode = UserAgentMode.MOBILE,
  val upgradedFromHttpUrl: String? = null,
  val isLoading: Boolean = false,
  val progress: Int = 0,
  val canGoBack: Boolean = false,
  val canGoForward: Boolean = false,
  val securityState: SecurityState = SecurityState.HOME,
  val trackersBlockedCount: Int = 0,
  val errorState: PageError? = null,
  val httpWarning: HttpWarningState? = null,
  val faviconInitial: String = "",
  val lastActiveAt: Long = System.currentTimeMillis(),
  val groupId: String? = null
) {
  val isDesktopMode: Boolean get() = userAgentMode == UserAgentMode.DESKTOP
}

data class ClosedTabRecord(
  val title: String,
  val url: String,
  val closedAt: Long = System.currentTimeMillis()
)

data class BookmarkItem(
  val id: Long = 0L,
  val title: String,
  val url: String,
  val folder: String = "Bookmarks",
  val createdAt: Long = System.currentTimeMillis()
)

data class HistoryItem(
  val id: Long = 0L,
  val title: String,
  val url: String,
  val visitedAt: Long = System.currentTimeMillis()
)

enum class DownloadStatus {
  PENDING_CONSENT,
  DOWNLOADING,
  PAUSED,
  COMPLETED,
  CANCELLED,
  FAILED
}

data class PendingDownloadConsent(
  val id: String,
  val url: String,
  val fileName: String,
  val host: String,
  val mimeType: String,
  val contentLengthBytes: Long,
  val isHttps: Boolean,
  val isPrivateTab: Boolean,
  val isRiskyFileType: Boolean = false
)

data class DownloadRecord(
  val id: String,
  val url: String,
  val fileName: String,
  val mimeType: String,
  val totalBytes: Long,
  val downloadedBytes: Long,
  val status: DownloadStatus,
  val localFilePath: String? = null,
  val contentUriString: String? = null,
  val errorMessage: String? = null,
  val isPrivate: Boolean = false,
  val createdAt: Long = System.currentTimeMillis()
)

enum class SearchEngine(
  val id: String,
  val label: String,
  val queryTemplate: String
) {
  DUCKDUCKGO("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
  STARTPAGE("startpage", "Startpage", "https://www.startpage.com/do/dsearch?query=%s"),
  QWANT("qwant", "Qwant", "https://www.qwant.com/?q=%s"),
  BRAVE("brave", "Brave Search", "https://search.brave.com/search?q=%s"),
  WIKIPEDIA("wiki", "Wikipedia", "https://en.wikipedia.org/wiki/Special:Search?search=%s"),
  GOOGLE("google", "Google", "https://www.google.com/search?q=%s"),
  CUSTOM("custom", "Custom", "https://duckduckgo.com/?q=%s");

  companion object {
    fun fromId(id: String): SearchEngine {
      return entries.firstOrNull { it.id == id } ?: DUCKDUCKGO
    }
  }
}

enum class ThemeMode(val id: String) {
  SYSTEM("system"),
  LIGHT("light"),
  DARK("dark");

  companion object {
    fun fromId(id: String): ThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
  }
}

data class SitePermissionRule(
  val origin: String,
  val kind: WebPermissionKind,
  val allowed: Boolean
)

data class SettingsState(
  val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
  val customSearchTemplate: String = "https://duckduckgo.com/?q=%s",
  val homepageUrl: String = "",
  val retainOpenTabs: Boolean = true,
  val httpsOnlyEnabled: Boolean = true,
  val blockThirdPartyCookies: Boolean = false,
  val trackerBlockingEnabled: Boolean = true,
  val zeroToleranceAdBlock: Boolean = false,
  val studioAudioEnabled: Boolean = false,
  val privacyLockEnabled: Boolean = false,
  val privacyLockPinHash: String = "",
  val historyEnabled: Boolean = true,
  val doNotTrackEnabled: Boolean = true,
  val javascriptEnabled: Boolean = true,
  val textZoomPercent: Int = 100,
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val dynamicColor: Boolean = false,
  val nightWebMode: Boolean = false,
  val noImageMode: Boolean = false,
  val customBlockedHosts: List<String> = emptyList(),
  val readerFontSizeSp: Int = 18,
  val readerDarkMode: Boolean = false,
  val backgroundPlayEnabled: Boolean = true,
  val dataSaverEnabled: Boolean = false,
  val screenFilterEnabled: Boolean = false,
  val screenFilterType: ScreenFilterType = ScreenFilterType.WARM_AMBER,
  val screenFilterOpacity: Float = 0.35f,
  val cleanModeEnabled: Boolean = false,
  val nothingThemeEnabled: Boolean = false,
  val oneHandedModeEnabled: Boolean = false,
  val oneHandedHandPreference: OneHandedPreference = OneHandedPreference.RIGHT,
  val grayscaleModeEnabled: Boolean = false
)

enum class OneHandedPreference(val id: String, val label: String) {
  RIGHT("right", "Right Hand"),
  LEFT("left", "Left Hand"),
  CENTER("center", "Centered");

  companion object {
    fun fromId(id: String): OneHandedPreference = entries.firstOrNull { it.id == id } ?: RIGHT
  }
}

enum class ScreenFilterType(val id: String, val label: String, val colorHex: Long) {
  WARM_AMBER("warm_amber", "Warm Amber (Eye Care)", 0xFFFFB74D),
  NIGHT_DIMMER("night_dimmer", "Night Dimmer (OLED)", 0xFF000000);

  companion object {
    fun fromId(id: String): ScreenFilterType = entries.firstOrNull { it.id == id } ?: WARM_AMBER
  }
}

data class DetectedMedia(
  val url: String,
  val title: String,
  val mimeType: String,
  val formatLabel: String = "MEDIA",
  val detectedAt: Long = System.currentTimeMillis()
)

data class ReaderArticle(
  val title: String,
  val siteHost: String,
  val paragraphs: List<String>
)

data class AppUpdateInfo(
  val versionName: String,
  val downloadUrl: String,
  val releaseNotes: String = "",
  val sizeBytes: Long = 0L
)
