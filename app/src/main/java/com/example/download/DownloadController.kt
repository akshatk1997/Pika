package com.example.download

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.model.DownloadRecord
import com.example.model.DownloadStatus
import com.example.model.PendingDownloadConsent
import com.example.security.UrlValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Consent-first download manager using HttpURLConnection with explicit redirect/downgrade checks
 * and zero-permission MediaStore.Downloads (API 29-37) or FileProvider (API 26-28).
 */
class DownloadController(
  private val context: Context,
  private val scope: CoroutineScope
) {

  private val _downloads = MutableStateFlow<List<DownloadRecord>>(emptyList())
  val downloads: StateFlow<List<DownloadRecord>> = _downloads.asStateFlow()

  private val _pendingConsent = MutableStateFlow<PendingDownloadConsent?>(null)
  val pendingConsent: StateFlow<PendingDownloadConsent?> = _pendingConsent.asStateFlow()

  private val activeJobs = ConcurrentHashMap<String, Job>()
  private val activeConnections = ConcurrentHashMap<String, HttpURLConnection>()
  private val pausedIds = ConcurrentHashMap.newKeySet<String>()

  fun requestDownloadConsent(
    url: String,
    contentDisposition: String?,
    mimeType: String?,
    contentLength: Long,
    isPrivateTab: Boolean
  ) {
    if (!UrlValidator.isSafeWebUrl(url)) return
    val guessedName = guessFileName(url, contentDisposition, mimeType)
    val safeName = UrlValidator.sanitizeFilename(guessedName)
    val cleanMime = sanitizeMimeType(mimeType)
    val host = UrlValidator.extractHost(url).ifEmpty { "unknown" }
    val isRisky = isRiskyFileType(safeName, cleanMime)
    _pendingConsent.value = PendingDownloadConsent(
      id = UUID.randomUUID().toString(),
      url = url,
      fileName = safeName,
      host = host,
      mimeType = cleanMime,
      contentLengthBytes = contentLength,
      isHttps = UrlValidator.isHttpsUrl(url),
      isPrivateTab = isPrivateTab,
      isRiskyFileType = isRisky
    )
  }

  fun dismissPendingConsent() {
    _pendingConsent.value = null
  }

  fun approvePendingDownload(customFileName: String? = null) {
    val consent = _pendingConsent.value ?: return
    _pendingConsent.value = null

    val finalName = if (customFileName.isNullOrBlank()) {
      consent.fileName
    } else {
      UrlValidator.sanitizeFilename(customFileName)
    }

    val initialRecord = DownloadRecord(
      id = consent.id,
      url = consent.url,
      fileName = finalName,
      mimeType = consent.mimeType,
      totalBytes = consent.contentLengthBytes,
      downloadedBytes = 0L,
      status = DownloadStatus.DOWNLOADING,
      isPrivate = consent.isPrivateTab
    )
    _downloads.update { listOf(initialRecord) + it }
    launchDownload(initialRecord)
  }

  fun enqueueDirectDownload(
    url: String,
    fileName: String? = null,
    mimeType: String? = null,
    isPrivateTab: Boolean = false
  ) {
    if (!UrlValidator.isSafeWebUrl(url)) return
    val guessedName = fileName?.ifBlank { null } ?: guessFileName(url, null, mimeType)
    val safeName = UrlValidator.sanitizeFilename(guessedName)
    val cleanMime = sanitizeMimeType(mimeType)
    val record = DownloadRecord(
      id = UUID.randomUUID().toString(),
      url = url,
      fileName = safeName,
      mimeType = cleanMime,
      totalBytes = 0L,
      downloadedBytes = 0L,
      status = DownloadStatus.DOWNLOADING,
      isPrivate = isPrivateTab
    )
    _downloads.update { listOf(record) + it }
    launchDownload(record)
  }

  fun retryDownload(record: DownloadRecord) {
    if (!UrlValidator.isSafeWebUrl(record.url)) return
    activeJobs.remove(record.id)?.cancel()
    val restarted = record.copy(
      downloadedBytes = 0L,
      status = DownloadStatus.DOWNLOADING,
      errorMessage = null,
      contentUriString = null,
      localFilePath = null
    )
    _downloads.update { list -> list.map { if (it.id == record.id) restarted else it } }
    launchDownload(restarted)
  }

  private val _wifiOnlyDownloads = MutableStateFlow(false)
  val wifiOnlyDownloads: StateFlow<Boolean> = _wifiOnlyDownloads.asStateFlow()

  fun setWifiOnlyDownloads(enabled: Boolean) {
    _wifiOnlyDownloads.value = enabled
  }

  fun isWifiConnected(): Boolean {
    return try {
      val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return true
      val net = cm.activeNetwork ?: return false
      val caps = cm.getNetworkCapabilities(net) ?: return false
      caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
    } catch (_: Throwable) {
      true
    }
  }

  private fun launchDownload(record: DownloadRecord) {
    if (_wifiOnlyDownloads.value && !isWifiConnected()) {
      _downloads.update { list ->
        list.map {
          if (it.id == record.id) it.copy(status = DownloadStatus.PAUSED, errorMessage = "Waiting for Wi-Fi") else it
        }
      }
      return
    }
    val job = scope.launch(Dispatchers.IO) {
      executeDownload(record)
    }
    activeJobs[record.id] = job
  }

  fun pauseDownload(id: String) {
    pausedIds.add(id)
    activeConnections.remove(id)?.let { conn ->
      try { conn.disconnect() } catch (_: Throwable) {}
    }
    activeJobs.remove(id)?.cancel()
    _downloads.update { list ->
      list.map {
        if (it.id == id && it.status == DownloadStatus.DOWNLOADING) {
          it.copy(status = DownloadStatus.PAUSED, errorMessage = "Paused")
        } else it
      }
    }
  }

  fun resumeDownload(record: DownloadRecord) {
    if (!UrlValidator.isSafeWebUrl(record.url)) return
    pausedIds.remove(record.id)
    val latest = _downloads.value.firstOrNull { it.id == record.id } ?: record
    if (_wifiOnlyDownloads.value && !isWifiConnected()) {
      _downloads.update { list ->
        list.map { if (it.id == latest.id) it.copy(status = DownloadStatus.PAUSED, errorMessage = "Waiting for Wi-Fi") else it }
      }
      return
    }
    val resumed = latest.copy(status = DownloadStatus.DOWNLOADING, errorMessage = null)
    _downloads.update { list -> list.map { if (it.id == latest.id) resumed else it } }
    launchDownload(resumed)
  }

  fun cancelDownload(id: String) {
    activeJobs.remove(id)?.cancel()
    _downloads.update { list ->
      list.map { if (it.id == id && (it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PAUSED)) it.copy(status = DownloadStatus.CANCELLED) else it }
    }
  }

  fun deleteDownload(id: String) {
    activeJobs.remove(id)?.cancel()
    _downloads.update { list -> list.filterNot { it.id == id } }
  }

  fun clearPrivateDownloads() {
    val privateIds = _downloads.value.filter { it.isPrivate }.map { it.id }
    privateIds.forEach { activeJobs.remove(it)?.cancel() }
    _downloads.update { list -> list.filterNot { it.isPrivate } }
  }

  fun clearAllDownloads() {
    activeJobs.values.forEach { it.cancel() }
    activeJobs.clear()
    _downloads.value = emptyList()
  }

  fun openDownloadedFile(record: DownloadRecord): Boolean {
    val uri = resolvePlayableUri(record) ?: return false
    val resolvedMime = if (record.fileName.endsWith(".apk", ignoreCase = true)) {
      "application/vnd.android.package-archive"
    } else {
      sanitizeMimeType(record.mimeType)
    }
    return try {
      val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, resolvedMime)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      context.startActivity(intent)
      true
    } catch (_: Throwable) {
      try {
        val fallback = Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(uri, "*/*")
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(fallback, record.fileName).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
      } catch (_: Throwable) {
        false
      }
    }
  }

  fun revealDownloadedLocation(record: DownloadRecord): Boolean {
    val uri = resolvePlayableUri(record) ?: return false
    return try {
      val intent = Intent(Intent.ACTION_SEND).apply {
        type = sanitizeMimeType(record.mimeType)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      val chooser = Intent.createChooser(intent, record.fileName).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(chooser)
      true
    } catch (_: Throwable) {
      false
    }
  }

  private fun ensureDownloadChannel(nm: android.app.NotificationManager?) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
      val ch = android.app.NotificationChannel(
        "kio_downloads",
        "Downloads",
        android.app.NotificationManager.IMPORTANCE_LOW
      ).apply {
        description = "File download progress and completion"
        setShowBadge(false)
      }
      nm.createNotificationChannel(ch)
    }
  }

  private fun postDownloadProgressNotification(id: String, fileName: String, downloaded: Long, total: Long) {
    try {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
      ensureDownloadChannel(nm)
      val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        android.app.Notification.Builder(context, "kio_downloads")
      } else {
        @Suppress("DEPRECATION")
        android.app.Notification.Builder(context)
      }
      val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
      builder
        .setSmallIcon(com.example.R.drawable.ic_notification)
        .setContentTitle("Downloading $fileName")
        .setContentText(
          if (total > 0L) "$pct% • ${android.text.format.Formatter.formatShortFileSize(context, downloaded)} / ${android.text.format.Formatter.formatShortFileSize(context, total)}"
          else android.text.format.Formatter.formatShortFileSize(context, downloaded)
        )
        .setProgress(100, pct, total <= 0L)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
      nm.notify(id.hashCode(), builder.build())
    } catch (_: Throwable) {
    }
  }

  private fun postDownloadCompletedNotification(record: DownloadRecord) {
    try {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
      ensureDownloadChannel(nm)
      val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        android.app.Notification.Builder(context, "kio_downloads")
      } else {
        @Suppress("DEPRECATION")
        android.app.Notification.Builder(context)
      }
      val openIntent = Intent(context, com.example.MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
      val pi = android.app.PendingIntent.getActivity(
        context,
        record.id.hashCode(),
        openIntent,
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
      )
      builder
        .setSmallIcon(com.example.R.drawable.ic_notification)
        .setContentTitle("Download complete")
        .setContentText("${record.fileName} (${android.text.format.Formatter.formatShortFileSize(context, record.downloadedBytes)})")
        .setContentIntent(pi)
        .setOngoing(false)
        .setAutoCancel(true)
      nm.notify(record.id.hashCode(), builder.build())
    } catch (_: Throwable) {
    }
  }

  private fun resolvePlayableUri(record: DownloadRecord): Uri? {
    record.contentUriString?.let { return Uri.parse(it) }
    val path = record.localFilePath ?: return null
    val file = File(path)
    if (!file.exists()) return null
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
  }

  private fun executeDownload(record: DownloadRecord) {
    var connection: HttpURLConnection? = null
    var mediaUri: Uri? = null
    var localFile: File? = null
    var output: OutputStream? = null

    try {
      val existingFile = record.localFilePath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
      val existingBytes = existingFile?.length() ?: 0L
      var currentUrl = record.url
      var hops = 0
      while (true) {
        val urlObj = URI(currentUrl).toURL()
        connection = (urlObj.openConnection() as HttpURLConnection).apply {
          connectTimeout = 15_000
          readTimeout = 30_000
          instanceFollowRedirects = false
          setRequestProperty("DNT", "1")
          setRequestProperty("Sec-GPC", "1")
          if (existingBytes > 0L) {
            setRequestProperty("Range", "bytes=$existingBytes-")
          }
        }
        val code = connection.responseCode
        if (code in 300..399) {
          val location = connection.getHeaderField("Location")
          connection.disconnect()
          if (location.isNullOrBlank() || hops >= 5) {
            updateRecord(record.id) {
              it.copy(status = DownloadStatus.FAILED, errorMessage = "Too many redirects")
            }
            return
          }
          val resolved = URI(currentUrl).resolve(location).toString()
          if (!UrlValidator.isSafeWebUrl(resolved) ||
            (UrlValidator.isHttpsUrl(currentUrl) && UrlValidator.isHttpUrl(resolved))
          ) {
            updateRecord(record.id) {
              it.copy(status = DownloadStatus.FAILED, errorMessage = "Blocked unsafe redirect")
            }
            return
          }
          currentUrl = resolved
          hops++
          continue
        }
        if (code !in 200..299) {
          updateRecord(record.id) {
            it.copy(status = DownloadStatus.FAILED, errorMessage = "HTTP $code")
          }
          return
        }
        break
      }

      val activeConn = connection ?: return
      activeConnections[record.id] = activeConn
      val isPartial = activeConn.responseCode == HttpURLConnection.HTTP_PARTIAL && existingFile != null && existingBytes > 0L
      val cleanMime = sanitizeMimeType(activeConn.contentType ?: record.mimeType)
      val contentLen = activeConn.contentLengthLong
      val total = when {
        isPartial && contentLen > 0L -> existingBytes + contentLen
        contentLen > 0L -> contentLen
        else -> record.totalBytes
      }
      val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        ?: File(context.filesDir, "downloads")
      if (!dir.exists()) dir.mkdirs()
      val dest = existingFile ?: File(dir, "${System.currentTimeMillis()}_${record.fileName}")
      localFile = dest
      updateRecord(record.id) { it.copy(localFilePath = dest.absolutePath, totalBytes = total) }
      output = FileOutputStream(dest, isPartial)

      val out = output ?: throw IllegalStateException("Unable to open output stream")
      activeConn.inputStream.use { input ->
        out.use { stream ->
          val buffer = ByteArray(8192)
          var downloaded = if (isPartial) existingBytes else 0L
          var lastEmit = 0L
          var lastNotify = 0L
          postDownloadProgressNotification(record.id, record.fileName, 0L, total)
          while (true) {
            if (pausedIds.contains(record.id) || activeJobs[record.id]?.isCancelled == true) {
              throw kotlinx.coroutines.CancellationException("Paused or cancelled by user")
            }
            val read = input.read(buffer)
            if (read <= 0) break
            stream.write(buffer, 0, read)
            downloaded += read
            val now = System.currentTimeMillis()
            if (now - lastEmit > 150L) {
              lastEmit = now
              updateRecord(record.id) {
                it.copy(totalBytes = total, downloadedBytes = downloaded)
              }
            }
            if (now - lastNotify > 600L) {
              lastNotify = now
              postDownloadProgressNotification(record.id, record.fileName, downloaded, total)
            }
          }
          stream.flush()
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaUri != null) {
            val doneValues = ContentValues().apply {
              put(MediaStore.Downloads.IS_PENDING, 0)
            }
            context.contentResolver.update(mediaUri, doneValues, null, null)
          }
          updateRecord(record.id) {
            it.copy(
              mimeType = cleanMime,
              totalBytes = if (total > 0) total else downloaded,
              downloadedBytes = downloaded,
              status = DownloadStatus.COMPLETED,
              contentUriString = mediaUri?.toString(),
              localFilePath = localFile?.absolutePath
            )
          }
          postDownloadCompletedNotification(
            record.copy(
              mimeType = cleanMime,
              totalBytes = if (total > 0) total else downloaded,
              downloadedBytes = downloaded,
              status = DownloadStatus.COMPLETED,
              contentUriString = mediaUri?.toString(),
              localFilePath = localFile?.absolutePath
            )
          )
        }
      }
    } catch (_: kotlinx.coroutines.CancellationException) {
      cleanupPartial(mediaUri, localFile)
      updateRecord(record.id) { it.copy(status = DownloadStatus.CANCELLED) }
    } catch (t: Throwable) {
      cleanupPartial(mediaUri, localFile)
      if (!pausedIds.contains(record.id)) {
        updateRecord(record.id) {
          it.copy(
            status = DownloadStatus.FAILED,
            errorMessage = UrlValidator.sanitizeDisplayText(t.message ?: "Download failed", 120)
          )
        }
      }
    } finally {
      activeConnections.remove(record.id)
      activeJobs.remove(record.id)
      connection?.disconnect()
    }
  }

  private fun cleanupPartial(mediaUri: Uri?, localFile: File?) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaUri != null) {
      try {
        context.contentResolver.delete(mediaUri, null, null)
      } catch (_: Throwable) {
      }
    }
    localFile?.delete()
  }

  private fun updateRecord(id: String, transform: (DownloadRecord) -> DownloadRecord) {
    _downloads.update { list -> list.map { if (it.id == id) transform(it) else it } }
  }

  companion object {
    private val riskyExtensions = setOf(
      "apk", "dex", "exe", "bat", "cmd", "msi", "vbs", "sh", "jar", "scr", "deb", "rpm", "bin", "elf"
    )
    private val riskyMimeTypes = setOf(
      "application/vnd.android.package-archive",
      "application/x-msdownload",
      "application/x-msdos-program",
      "application/x-executable",
      "application/x-sh",
      "application/x-shellscript"
    )

    fun isRiskyFileType(fileName: String, mimeType: String?): Boolean {
      val ext = fileName.substringAfterLast('.', "").lowercase()
      if (ext in riskyExtensions) return true
      val cleanMime = sanitizeMimeType(mimeType)
      return cleanMime in riskyMimeTypes
    }

    fun sanitizeMimeType(rawMime: String?): String {
      val clean = rawMime?.substringBefore(';')?.trim()?.lowercase()
      return if (clean.isNullOrBlank() || !clean.contains('/')) "application/octet-stream" else clean
    }

    fun guessFileName(url: String, contentDisposition: String?, mimeType: String?): String {
      if (!contentDisposition.isNullOrBlank()) {
        val match = Regex("""filename\*?=(?:UTF-8'')?["']?([^"';]+)["']?""", RegexOption.IGNORE_CASE)
          .find(contentDisposition)
        if (match != null) return match.groupValues[1]
      }
      val pathSegment = try {
        URI(url).path.substringAfterLast('/').takeIf { it.isNotBlank() }
      } catch (_: Throwable) {
        null
      }
      if (pathSegment != null && pathSegment.contains('.')) return pathSegment
      val cleanMime = sanitizeMimeType(mimeType)
      val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(cleanMime) ?: "bin"
      return (pathSegment ?: "download") + "." + ext
    }
  }
}
