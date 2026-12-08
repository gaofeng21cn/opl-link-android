package cn.onepersonlab.opl.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import cn.onepersonlab.opl.link.runtime.LocalRuntimeOwner
import cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Keeps the user-started local Studio process observable and offers an explicit stop action. */
class LocalRuntimeForegroundService : Service() {
    private val worker: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "opl-local-runtime-service").apply { isDaemon = true }
    }
    @Volatile private var finishing = false
    @Volatile private var healthCheckStarted = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopFromNotification(startId)
            ACTION_RUNNING -> {
                acquireLocks()
                updateNotification("本机 OPL App 正在运行")
            }
            ACTION_FINISH -> finishForegroundService(startId)
            ACTION_START, null -> startForegroundNotification()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTimeout(startId: Int, foregroundServiceType: Int) {
        releaseLocks()
        stopRuntimeSynchronously()
        finishForegroundService(startId)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        releaseLocks()
        if (!finishing && LocalRuntimeOwner.manager(this).snapshot().status == LocalRuntimeStatus.RUNNING) {
            // Service destruction outside the explicit stop path must also end the child process.
            Thread({ stopRuntimeSynchronously() }, "opl-local-runtime-service-cleanup").apply {
                isDaemon = true
                start()
            }
        }
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification("正在启动本机 OPL App"),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        if (!healthCheckStarted) {
            healthCheckStarted = true
            worker.scheduleWithFixedDelay(::checkRuntimeHealth, HEALTH_INTERVAL_SECONDS, HEALTH_INTERVAL_SECONDS, TimeUnit.SECONDS)
        }
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    private fun notification(message: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            OPEN_REQUEST_CODE,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = stopActionPendingIntent(this)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_opl_link)
            .setContentTitle("OPL Link 本机节点")
            .setContentText(message)
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "停止", stop)
            .build()
    }

    private fun stopFromNotification(startId: Int) {
        worker.execute {
            stopRuntimeSynchronously()
            runCatching {
                runBlocking { (application as LinkApplication).localRuntimeManager?.refresh() }
            }
            runOnUiThread { finishForegroundService(startId) }
        }
    }

    private fun checkRuntimeHealth() {
        if (finishing) return
        val snapshot = runCatching { LocalRuntimeOwner.manager(this).health() }.getOrNull()
        if (snapshot?.status == LocalRuntimeStatus.RUNNING) {
            updateNotification("本机 OPL App 正在运行")
            return
        }
        stopRuntimeSynchronously()
        runCatching {
            runBlocking { (application as LinkApplication).localRuntimeManager?.refresh() }
        }
        runOnUiThread { finishForegroundService(0) }
    }

    private fun stopRuntimeSynchronously() {
        releaseLocks()
        runCatching { LocalRuntimeOwner.manager(this).stop() }
        (application as? LinkApplication)?.repository?.deactivateLocalHost()
    }

    @Synchronized
    private fun acquireLocks() {
        if (wakeLock?.isHeld != true) {
            runCatching {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "opl-link:local-runtime").apply {
                    setReferenceCounted(false)
                    acquire(6 * 60 * 60 * 1000L)
                }
            }
        }
        if (wifiLock?.isHeld != true) {
            runCatching {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "opl-link:local-runtime-wifi").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    @Synchronized
    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wifiLock = null
    }

    private fun finishForegroundService(startId: Int) {
        finishing = true
        releaseLocks()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (startId > 0) stopSelfResult(startId) else stopSelf()
    }

    private fun runOnUiThread(action: () -> Unit) {
        Handler(Looper.getMainLooper()).post(action)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "本机节点", NotificationManager.IMPORTANCE_LOW).apply {
                description = "仅在本机 Linux 运行时工作时显示"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "opl_local_runtime"
        private const val NOTIFICATION_ID = 4102
        private const val OPEN_REQUEST_CODE = 4103
        private const val STOP_REQUEST_CODE = 4104
        private const val HEALTH_INTERVAL_SECONDS = 15L
        private const val ACTION_START = "cn.onepersonlab.opl.link.action.LOCAL_RUNTIME_START"
        private const val ACTION_RUNNING = "cn.onepersonlab.opl.link.action.LOCAL_RUNTIME_RUNNING"
        private const val ACTION_STOP = "cn.onepersonlab.opl.link.action.LOCAL_RUNTIME_STOP"
        private const val ACTION_FINISH = "cn.onepersonlab.opl.link.action.LOCAL_RUNTIME_FINISH"

        fun start(context: Context) {
            val intent = Intent(context, LocalRuntimeForegroundService::class.java).setAction(ACTION_START)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun runtimeStarted(context: Context) = send(context, ACTION_RUNNING)

        fun runtimeStartFailed(context: Context) = context.stopService(Intent(context, LocalRuntimeForegroundService::class.java))

        fun runtimeStopped(context: Context) = context.stopService(Intent(context, LocalRuntimeForegroundService::class.java))

        internal fun stopActionPendingIntent(context: Context): PendingIntent = PendingIntent.getService(
            context,
            STOP_REQUEST_CODE,
            Intent(context, LocalRuntimeForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun send(context: Context, action: String) {
            context.startService(Intent(context, LocalRuntimeForegroundService::class.java).setAction(action))
        }
    }
}
