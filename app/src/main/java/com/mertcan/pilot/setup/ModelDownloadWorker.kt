package com.mertcan.pilot.setup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext
import org.json.JSONObject

class ModelDownloadWorker(
    appContext: Context,
    workerParameters: WorkerParameters
) : CoroutineWorker(appContext, workerParameters) {

    private val preferences = applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun getForegroundInfo(): ForegroundInfo {
        ensureNotificationChannel()
        return foregroundInfo(
            notification("PILOT yerel yapay zekâ dosyaları hazırlanıyor", null, true)
        )
    }

    override suspend fun doWork(): Result {
        preferences.edit().putString(KEY_STATE, "RUNNING").apply()

        return try {
            checkAvailableStorage()
            setForeground(getForegroundInfo())

            val totalAssets = ModelCatalog.assets.size
            var completedAssets = 0

            ModelCatalog.assets.forEach { asset ->
                coroutineContext.ensureActive()

                if (asset.kind == ModelAssetKind.VOSK_ARCHIVE && isVoskInstalled()) {
                    completedAssets++
                    publishAssetProgress(asset, completedAssets, totalAssets, 100)
                    return@forEach
                }

                val file = downloadAsset(asset)

                when (asset.kind) {
                    ModelAssetKind.FILE -> Unit
                    ModelAssetKind.EMA_CONFIG -> validateEmaConfig(file)
                    ModelAssetKind.VOSK_ARCHIVE -> {
                        extractVoskArchive(file)
                        file.delete()
                    }
                }

                completedAssets++
                publishAssetProgress(asset, completedAssets, totalAssets, 100)
            }

            if (!isVoskInstalled()) {
                throw IOException("Vosk Türkçe modeli kurulum kontrolünden geçemedi.")
            }

            preferences.edit()
                .putString(KEY_STATE, "READY")
                .putBoolean(KEY_MODELS_READY, true)
                .apply()

            updateNotification(
                "PILOT yerel model dosyaları hazır",
                100,
                ongoing = false
            )
            Result.success()
        } catch (error: IOException) {
            // Network interruptions and incomplete transfers are retried by WorkManager.
            preferences.edit().putString(KEY_STATE, "RUNNING").apply()
            updateNotification(
                "PILOT indirmesi beklemede; bağlantı gelince devam edecek",
                null,
                ongoing = true
            )
            Result.retry()
        } catch (error: Exception) {
            preferences.edit()
                .putString(KEY_STATE, "FAILED")
                .putBoolean(KEY_MODELS_READY, false)
                .apply()

            updateNotification(
                "PILOT kurulumu tamamlanamadı: ${error.message ?: "bilinmeyen hata"}",
                null,
                ongoing = false
            )
            Result.failure(workDataOf("error" to (error.message ?: "Model kurulumu başarısız")))
        }
    }

    private fun checkAvailableStorage() {
        val stats = StatFs(applicationContext.filesDir.absolutePath)
        if (stats.availableBytes < ModelCatalog.MIN_FREE_SPACE_BYTES) {
            throw IllegalStateException(
                "Yerel yapay zekâ kurulumu için en az 1,2 GB boş alan gerekiyor."
            )
        }
    }

    private suspend fun downloadAsset(asset: ModelAsset): File = withContext(Dispatchers.IO) {
        val root = ModelCatalog.root(applicationContext)
        val target = File(root, asset.relativePath)
        target.parentFile?.mkdirs()

        if (isValidExistingFile(asset, target)) {
            return@withContext target
        }
        if (target.exists() && !target.delete()) {
            throw IOException("Eski model dosyası değiştirilemedi: ${asset.displayName}")
        }

        val partial = File(target.parentFile, target.name + ".part")
        var offset = partial.takeIf { it.exists() }?.length() ?: 0L

        val requestBuilder = Request.Builder()
            .url(asset.url)
            .header("User-Agent", "PILOT-Android-Model-Installer/1.0")
            .get()

        if (offset > 0L) {
            requestBuilder.header("Range", "bytes=$offset-")
        }

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 416) {
                if (asset.sha256 != null && partial.exists() &&
                    sha256(partial).equals(asset.sha256, ignoreCase = true)
                ) {
                    if (!partial.renameTo(target)) {
                        partial.copyTo(target, overwrite = true)
                        partial.delete()
                    }
                    return@withContext target
                }
                partial.delete()
                throw IOException("Sunucu indirme devamını kabul etmedi; yeniden denenecek.")
            }

            if (!response.isSuccessful) {
                throw IOException("Model sunucusu HTTP ${response.code} döndürdü.")
            }

            val append = offset > 0L && response.code == 206
            if (offset > 0L && !append) {
                offset = 0L
            }

            if (append) {
                val rangeStart = response.header("Content-Range")
                    ?.substringAfter("bytes ")
                    ?.substringBefore("-")
                    ?.toLongOrNull()

                if (rangeStart != null && rangeStart != offset) {
                    partial.delete()
                    throw IOException("İndirme devam aralığı doğrulanamadı.")
                }
            }

            val body = response.body ?: throw IOException("Model yanıtı boş.")
            val responseLength = body.contentLength()
            val totalBytes = when {
                asset.expectedBytes > 0L -> asset.expectedBytes
                responseLength > 0L -> responseLength + offset
                else -> -1L
            }

            var currentBytes = offset
            var lastUiUpdate = 0L

            FileOutputStream(partial, append).use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break

                        output.write(buffer, 0, count)
                        currentBytes += count

                        val now = System.currentTimeMillis()
                        if (now - lastUiUpdate >= UI_UPDATE_INTERVAL_MS) {
                            val percent = if (totalBytes > 0L) {
                                ((currentBytes * 100L) / totalBytes).toInt().coerceIn(0, 99)
                            } else {
                                null
                            }

                            setProgress(
                                workDataOf(
                                    "asset" to asset.id,
                                    "assetName" to asset.displayName,
                                    "assetProgress" to (percent ?: -1),
                                    "bytesDownloaded" to currentBytes,
                                    "bytesTotal" to totalBytes
                                )
                            )

                            updateNotification(
                                "İndiriliyor: ${asset.displayName}",
                                percent,
                                ongoing = true
                            )
                            lastUiUpdate = now
                        }
                    }
                }
                output.fd.sync()
            }
        }

        if (asset.expectedBytes > 0L && partial.length() != asset.expectedBytes) {
            if (partial.length() > asset.expectedBytes) partial.delete()
            throw IOException(
                "${asset.displayName} boyutu beklenenden farklı; indirme yeniden denenecek."
            )
        }

        asset.sha256?.let { expected ->
            val actual = sha256(partial)
            if (!actual.equals(expected, ignoreCase = true)) {
                partial.delete()
                throw SecurityException("${asset.displayName} SHA-256 doğrulaması başarısız.")
            }
        }

        if (!partial.renameTo(target)) {
            partial.copyTo(target, overwrite = true)
            partial.delete()
        }

        target
    }

    private fun isValidExistingFile(asset: ModelAsset, file: File): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        if (asset.expectedBytes > 0L && file.length() != asset.expectedBytes) return false

        asset.sha256?.let { expected ->
            if (!sha256(file).equals(expected, ignoreCase = true)) return false
        }

        if (asset.kind == ModelAssetKind.EMA_CONFIG) {
            return runCatching { validateEmaConfig(file) }.isSuccess
        }

        return true
    }

    private fun validateEmaConfig(file: File) {
        val json = JSONObject(file.readText())
        require(json.optString("model") == "canberkkkkkk/ema-lightning") {
            "EMA Lightning config model identity is not recognized."
        }
        require(json.optInt("sample_rate") == 48_000) {
            "EMA Lightning config sample rate is not 48 kHz."
        }

        val entries = json.optJSONArray("files")
            ?: throw IllegalArgumentException("EMA Lightning config has no file manifest.")

        val remoteHashes = buildMap {
            for (index in 0 until entries.length()) {
                val item = entries.getJSONObject(index)
                put(item.getString("file"), item.getString("sha256"))
            }
        }

        ModelCatalog.assets
            .filter { it.id.startsWith("ema_") && it.kind == ModelAssetKind.FILE }
            .forEach { asset ->
                val fileName = File(asset.relativePath).name
                require(remoteHashes[fileName].equals(asset.sha256, ignoreCase = true)) {
                    "EMA Lightning upstream manifest changed for $fileName."
                }
            }
    }

    private fun extractVoskArchive(archive: File) {
        val destinationRoot = File(ModelCatalog.root(applicationContext), "stt")
        destinationRoot.mkdirs()
        val canonicalRoot = destinationRoot.canonicalFile
        var expandedBytes = 0L

        ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val outputFile = File(destinationRoot, entry.name)
                val canonicalOutput = outputFile.canonicalFile

                if (!canonicalOutput.path.startsWith(canonicalRoot.path + File.separator)) {
                    throw SecurityException("Vosk arşivinde geçersiz dosya yolu bulundu.")
                }

                if (entry.isDirectory) {
                    canonicalOutput.mkdirs()
                } else {
                    canonicalOutput.parentFile?.mkdirs()
                    FileOutputStream(canonicalOutput).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            expandedBytes += count
                            if (expandedBytes > MAX_VOSK_EXPANDED_BYTES) {
                                throw SecurityException("Vosk arşivi izin verilen boyutu aşıyor.")
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                }

                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val expectedDirectory = File(destinationRoot, "vosk-model-small-tr-0.3")
        val actualDirectory = if (isVoskModelDirectory(expectedDirectory)) {
            expectedDirectory
        } else {
            destinationRoot.walkTopDown()
                .maxDepth(4)
                .firstOrNull { it.isDirectory && isVoskModelDirectory(it) }
        } ?: throw IOException("Vosk arşivinden geçerli Türkçe model klasörü çıkarılamadı.")

        if (actualDirectory.canonicalFile != expectedDirectory.canonicalFile) {
            if (expectedDirectory.exists()) expectedDirectory.deleteRecursively()
            actualDirectory.copyRecursively(expectedDirectory, overwrite = true)
        }

        if (!isVoskModelDirectory(expectedDirectory)) {
            throw IOException("Vosk Türkçe model dosyaları eksik.")
        }
    }

    private fun isVoskInstalled(): Boolean {
        val directory = File(ModelCatalog.root(applicationContext), ModelCatalog.VOSK_MODEL_DIRECTORY)
        return isVoskModelDirectory(directory)
    }

    private fun isVoskModelDirectory(directory: File): Boolean {
        return File(directory, "final.mdl").isFile &&
            File(directory, "Gr.fst").isFile &&
            File(directory, "HCLr.fst").isFile
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(Locale.ROOT, byte.toInt() and 0xff)
        }
    }

    private suspend fun publishAssetProgress(
        asset: ModelAsset,
        completed: Int,
        total: Int,
        percent: Int
    ) {
        setProgress(
            workDataOf(
                "asset" to asset.id,
                "assetName" to asset.displayName,
                "assetProgress" to percent,
                "completedAssets" to completed,
                "totalAssets" to total
            )
        )
        updateNotification(
            "Hazır: ${asset.displayName} ($completed/$total)",
            percent,
            ongoing = true
        )
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                CHANNEL_ID,
                "PILOT model kurulumu",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "PILOT yerel yapay zekâ dosyalarının indirme durumu"
            }
            applicationContext.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun notification(
        message: String,
        progress: Int?,
        ongoing: Boolean
    ): Notification {
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("PILOT • Yerel yapay zekâ kurulumu")
            .setContentText(message)
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (progress == null) {
            if (ongoing) builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(100, progress.coerceIn(0, 100), false)
        }

        return builder.build()
    }

    private fun updateNotification(
        message: String,
        progress: Int?,
        ongoing: Boolean
    ) {
        ensureNotificationChannel()
        applicationContext.getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification(message, progress, ongoing))
    }

    private fun foregroundInfo(notification: Notification): ForegroundInfo {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val PREFS_NAME = "pilot_local_ai_setup"
        private const val KEY_STATE = "state"
        private const val KEY_MODELS_READY = "models_ready"
        private const val CHANNEL_ID = "pilot_model_setup"
        private const val NOTIFICATION_ID = 4201
        private const val UI_UPDATE_INTERVAL_MS = 1_500L
        private const val MAX_VOSK_EXPANDED_BYTES = 120L * 1024L * 1024L
    }
}
