package com.vocabulary.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.vocabulary.app.MainActivity
import com.vocabulary.app.VocabApp
import com.vocabulary.app.api.LanAddress
import com.vocabulary.app.api.LocalApiServer
import com.vocabulary.app.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 供界面观察的接入状态 */
object ApiState {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    internal fun setRunning(value: Boolean) {
        _running.value = value
    }

    internal fun setError(message: String?) {
        _error.value = message
    }
}

/**
 * 前台服务：在开启期间维持局域网 API。
 * 关闭开关或长时间无请求后自动停止。
 */
class LocalApiService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settings: SettingsStore
    private var server: LocalApiServer? = null
    private var watchdog: Job? = null

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startApi()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        watchdog?.cancel()
        server?.stop()
        server = null
        ApiState.setRunning(false)
        scope.cancel()
        super.onDestroy()
    }

    private fun startApi() {
        if (server != null) return

        val port = settings.apiPort
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(port),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
        )

        try {
            val versionName = packageManager.getPackageInfo(packageName, 0).versionName ?: "0.1.0"
            val api = LocalApiServer(
                database = (application as VocabApp).database,
                token = settings.apiToken,
                port = port,
                version = versionName
            )
            api.start()
            server = api
            ApiState.setRunning(true)
            ApiState.setError(null)
            startWatchdog()
        } catch (error: Exception) {
            ApiState.setError(error.message ?: "端口被占用，启动失败")
            ApiState.setRunning(false)
            stopSelf()
        }
    }

    private fun startWatchdog() {
        watchdog?.cancel()
        val minutes = settings.autoStopMinutes
        if (minutes <= 0) return

        watchdog = scope.launch {
            while (true) {
                delay(WATCHDOG_INTERVAL_MILLIS)
                val api = server ?: break
                val idleMillis = System.currentTimeMillis() - api.lastRequestAt
                if (idleMillis > minutes * 60_000L) {
                    stopSelf()
                    break
                }
            }
        }
    }

    private fun buildNotification(port: Int): Notification {
        val ip = LanAddress.currentIpv4()
        val address = if (ip != null) "http://$ip:$port" else "未连接到局域网"

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LocalApiService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Agent 接入已开启")
            .setContentText(address)
            .setStyle(NotificationCompat.BigTextStyle().bigText("电脑访问 $address\n${settings.autoStopMinutes} 分钟无请求会自动关闭"))
            .setContentIntent(openApp)
            .addAction(0, "停止", stopIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Agent 接入",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "维持电脑访问本机数据的局域网服务"
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_START = "com.vocabulary.app.action.START_API"
        const val ACTION_STOP = "com.vocabulary.app.action.STOP_API"

        private const val CHANNEL_ID = "local_api"
        private const val NOTIFICATION_ID = 1001
        private const val WATCHDOG_INTERVAL_MILLIS = 60_000L

        fun start(context: Context) {
            val intent = Intent(context, LocalApiService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocalApiService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
