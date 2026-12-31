package com.handroid.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

// Arayüzün izlediği durum
object EncodeState {
    var running by mutableStateOf(false)
    var progress by mutableStateOf<Float?>(null)
    var message by mutableStateOf("")
    var remaining by mutableStateOf("")
    val queue = mutableStateListOf<Job>()   // sırada bekleyenler
    val done = mutableStateListOf<Done>()
}

class Done(val name: String, val text: String, val input: Long, val output: Long) {}

class Job(val input: Uri, val name: String, val settings: EncodeSettings)

// Kodlama, uygulama arka plana geçse de sürsün diye ön plan servisinde çalışır
class EncodeService : Service() {

    private var sessionId: Long? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastPercent = -1
    private var inBytes = 0L
    @Volatile private var outBytes = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) {
            cancel()
            return START_NOT_STICKY
        }
        if (sessionId != null) return START_NOT_STICKY
        if (EncodeState.queue.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "handroid:encode")
            .apply { acquire(12 * 60 * 60 * 1000L) }
        next()
        return START_NOT_STICKY
    }

    private var current = ""

    // Sıradaki işi başlatır
    private fun next() {
        val job = EncodeState.queue.removeAt(0)
        current = job.name
        outBytes = 0L
        inBytes = Adaptive.read(this, job.input).bytes
        EncodeState.progress = 0f
        try {
            encode(job)
        } catch (e: Exception) {
            finish(tr("Başlatılamadı: ", "Could not start: ") + e.message)
        }
    }

    private fun encode(job: Job) {
        val temp = File(cacheDir, "encode.${job.settings.container.ext}")
        temp.delete()
        val duration = job.settings.durationSeconds?.times(1000) ?: durationMs(job.input)
        val args = Encoder.buildArgs(this, job.input, temp.absolutePath, job.settings)
        lastPercent = -1
        EncodeState.remaining = ""
        val began = SystemClock.elapsedRealtime()

        sessionId = FFmpegKit.executeWithArgumentsAsync(args, { session ->
            val result = when {
                ReturnCode.isSuccess(session.getReturnCode()) -> try {
                    val output = Encoder.fixSeeking(this, job.input, temp, job.settings)
                    val name = save(job, output)
                    outBytes = output.length()
                    if (output != temp) output.delete()
                    tr("Tamamlandı: ", "Done: ") + name
                } catch (e: Exception) {
                    tr("Kaydedilemedi: ", "Could not save: ") + e.message
                }
                ReturnCode.isCancel(session.getReturnCode()) -> tr("İptal edildi", "Cancelled")
                else -> tr("Kodlama başarısız:\n", "Encoding failed:\n") +
                        session.getOutput().orEmpty().trim().lines().takeLast(6).joinToString("\n")
            }
            temp.delete()
            Handler(Looper.getMainLooper()).post { finish(result) }
        }, null, { stats ->
            if (duration > 0) {
                val done = (stats.time.toDouble() / duration).toFloat().coerceIn(0f, 1f)
                EncodeState.progress = done
                val elapsed = SystemClock.elapsedRealtime() - began
                // İlk saniyelerde hız oturmadığı için süre gösterilmez
                if (elapsed > 3000 && done > 0.02f) {
                    val s = (elapsed * (1 - done) / done / 1000).toLong()
                    EncodeState.remaining = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
                    else "%d:%02d".format(s / 60, s % 60)
                }
                val percent = (done * 100).toInt()
                if (percent != lastPercent) {
                    lastPercent = percent
                    getSystemService(NotificationManager::class.java).notify(ID, notification(percent))
                }
            }
        }).getSessionId()
    }

    private fun durationMs(uri: Uri): Double {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(this, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull() ?: 0.0
        } catch (e: Exception) {
            0.0
        } finally {
            r.release()
        }
    }

    // Android 10+: Movies/Handroid. Daha eskide uygulamanın kendi Movies klasörü.
    private fun save(job: Job, temp: File): String {
        val container = job.settings.container
        val name = job.name.substringBeforeLast('.') + "_handroid." + container.ext
        val modified = if (job.settings.keepMetadata) lastModified(job.input) ?: takenDate(job.input) else null
        val taken = if (job.settings.keepMetadata) takenDate(job.input) ?: modified else null

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
            var target = File(dir, name)
            var n = 1
            while (target.exists()) target = File(dir, "${name.substringBeforeLast('.')} (${n++}).${container.ext}")
            temp.copyTo(target)
            modified?.let { target.setLastModified(it) }
            return target.absolutePath
        }

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, container.mime)
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Handroid")
            put(MediaStore.Video.Media.IS_PENDING, 1)
            taken?.let { put(MediaStore.Video.Media.DATE_TAKEN, it) }
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore")
        var dateSet = true
        try {
            contentResolver.openOutputStream(uri)!!.use { out -> temp.inputStream().use { it.copyTo(out) } }
            // Dosya tarihi, yayımlanmadan önce yazılır ki galeri doğru tarihi taransın
            if (modified != null) dateSet = setFileDate(uri, modified)
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
        if (modified != null) dateSet = setFileDate(uri, modified) || dateSet
        val saved = column(uri, MediaStore.Video.Media.DISPLAY_NAME) ?: name
        column(uri, MediaStore.Video.Media.DATA)?.let {
            MediaScannerConnection.scanFile(this, arrayOf(it), arrayOf(container.mime), null)
        }
        val warning = if (dateSet) "" else tr("\n(Dosya tarihi ayarlanamadı)", "\n(Could not set the file date)")
        return "Movies/Handroid/$saved$warning"
    }

    private fun column(uri: Uri, name: String): String? =
        contentResolver.query(uri, arrayOf(name), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun setFileDate(uri: Uri, millis: Long): Boolean {
        val path = column(uri, MediaStore.Video.Media.DATA) ?: return false
        return File(path).setLastModified(millis)
    }

    // Videonun içindeki çekim tarihi (UTC)
    private fun takenDate(uri: Uri): Long? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(this, uri)
            val text = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE) ?: return null
            val format = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US)
            format.timeZone = TimeZone.getTimeZone("UTC")
            // 1970 öncesi değerler "tarih yok" demektir
            format.parse(text)?.time?.takeIf { it > 0 }
        } catch (e: Exception) {
            null
        } finally {
            r.release()
        }
    }

    private fun lastModified(uri: Uri): Long? = try {
        contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)
            ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
    } catch (e: Exception) {
        null
    }

    private fun startInForeground() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, tr("Kodlama", "Encoding"), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val n = notification(0)
        when {
            Build.VERSION.SDK_INT >= 35 -> startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
            Build.VERSION.SDK_INT >= 29 -> startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else -> startForeground(ID, n)
        }
    }

    private fun notification(percent: Int): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(tr("Video kodlanıyor", "Encoding video"))
            .setContentText("%$percent ${EncodeState.remaining} · $current")
            .setProgress(100, percent, false)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun cancel() {
        sessionId?.let { FFmpegKit.cancel(it) } ?: stopSelf()
    }

    private fun finish(message: String) {
        // Sonuçlar alt alta birikir
        EncodeState.done.add(Done(current, message, inBytes, outBytes))
        sessionId = null
        if (EncodeState.queue.isNotEmpty()) {
            next()
            return
        }
        EncodeState.progress = null
        EncodeState.running = false
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // Android 15+ süre sınırı dolarsa
    override fun onTimeout(startId: Int, fgsType: Int) = cancel()

    override fun onDestroy() {
        if (EncodeState.running) {
            cancel()
            EncodeState.running = false
        }
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun tr(turkish: String, english: String) = if (Look.isTurkish()) turkish else english

    companion object {
        private const val CHANNEL = "encode"
        private const val ID = 1
        private const val CANCEL = "com.handroid.app.CANCEL"
        fun start(context: Context, input: Uri, name: String, settings: EncodeSettings) {
            EncodeState.queue.add(Job(input, name, settings))
            if (EncodeState.running) return
            EncodeState.running = true
            EncodeState.progress = 0f
            EncodeState.done.clear()
            context.startForegroundService(Intent(context, EncodeService::class.java))
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, EncodeService::class.java).setAction(CANCEL))
        }
    }
}
