package org.nyanpasu.android.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import io.github.oviron.libmihomo.Clash
import io.github.oviron.libmihomo.TunInterface
import org.json.JSONObject
import org.nyanpasu.android.MainActivity
import org.nyanpasu.android.R
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Owns the Android VPN lifecycle and hands the established TUN fd to Mihomo.
 * The native bridge takes ownership of the detached fd after startTUN().
 * Lifecycle and traffic are published through [VpnStatus].
 */
class NyanpasuVpnService : VpnService() {
    @Volatile
    private var tunStarted = false
    private var poller: ScheduledExecutorService? = null
    private var pollTask: ScheduledFuture<*>? = null

    // Keep Android's Boolean-returning VpnService.protect separate from the
    // bridge callback, whose TunInterface.protect method returns Unit.
    private val tunInterface = object : TunInterface {
        override fun protect(fd: Int) {
            if (!this@NyanpasuVpnService.protect(fd)) {
                Log.w(TAG, "VpnService.protect($fd) returned false")
            }
        }

        override fun resolverProcess(
            protocol: Int,
            source: String,
            target: String,
            uid: Int
        ): String = ""
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                teardown()
                VpnStatus.set(VpnState.Idle)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val state = VpnStatus.state.value
                if (state is VpnState.Connecting || state is VpnState.Connected) {
                    return START_NOT_STICKY
                }
                val profilePath = intent.getStringExtra(EXTRA_PROFILE_PATH)
                if (profilePath.isNullOrBlank()) {
                    VpnStatus.set(VpnState.Failed("No profile selected"))
                    stopSelf()
                    return START_NOT_STICKY
                }
                VpnStatus.set(VpnState.Connecting)
                startForeground(NOTIFICATION_ID, buildNotification())
                startMihomo(profilePath)
            }
        }
        return START_NOT_STICKY
    }

    private fun startMihomo(profilePath: String) {
        Thread {
            try {
                val source = File(profilePath)
                require(source.isFile) { "Profile file does not exist" }
                val home = File(filesDir, "mihomo").apply { mkdirs() }
                source.copyTo(File(home, "config.yaml"), overwrite = true)

                Clash.load(applicationInfo.nativeLibraryDir)
                check(Clash.bridgeABI() == Clash.EXPECTED_BRIDGE_ABI) {
                    "Mihomo bridge ABI mismatch"
                }
                val init = JSONObject()
                    .put("home-dir", home.absolutePath)
                    .put("version", Build.VERSION.SDK_INT)
                    .toString()

                Clash.quickSetup(init, "{}") { error ->
                    if (!error.isNullOrEmpty()) {
                        Log.e(TAG, "Mihomo initialization failed: $error")
                        failOnMainThread("Mihomo failed to load the profile: $error")
                    } else {
                        establishTunnel()
                    }
                }
            } catch (error: Throwable) {
                Log.e(TAG, "Unable to start Mihomo", error)
                failOnMainThread(error.message ?: error.javaClass.simpleName)
            }
        }.start()
    }

    private fun establishTunnel() {
        try {
            val settings = getSharedPreferences("vpn_settings", MODE_PRIVATE)
            val dns = settings.getString("dns", DNS_IPV4)?.trim().orEmpty().ifBlank { DNS_IPV4 }
            val mtu = settings.getInt("mtu", TUN_MTU).coerceIn(1280, 9000)
            val ipv6Enabled = settings.getBoolean("ipv6", true)
            val allowBypass = settings.getBoolean("allowBypass", false)

            val builder = Builder()
                .setSession("Clash Nyanpasu")
                .setMtu(mtu)
                .addAddress(TUN_IPV4, 30)
                .addRoute("0.0.0.0", 0)
                .addDnsServer(dns)
            // Mihomo's own outbound sockets are protected through TunInterface.protect,
            // so the app itself does not need to be excluded from the tunnel.
            if (allowBypass) builder.allowBypass()
            if (ipv6Enabled) {
                builder.addAddress(TUN_IPV6, 126)
                    .addRoute("::", 0)
            }
            val descriptor = builder.establish()
                ?: error("Android refused to establish the VPN (permission revoked?)")

            val fd = descriptor.detachFd()
            val tunAddresses = if (ipv6Enabled) "$TUN_IPV4/30,$TUN_IPV6/126" else "$TUN_IPV4/30"
            Clash.startTUN(
                fd = fd,
                cb = tunInterface,
                device = "nyanpasu",
                stack = "system",
                address = tunAddresses,
                dns = dns,
                mtu = mtu
            )
            tunStarted = true
            VpnStatus.set(VpnState.Connected)
            startTrafficPolling()
            Log.i(TAG, "Mihomo TUN started")
        } catch (error: Throwable) {
            Log.e(TAG, "Unable to establish Mihomo TUN", error)
            failOnMainThread(error.message ?: error.javaClass.simpleName)
        }
    }

    private fun startTrafficPolling() {
        stopTrafficPolling()
        val executor = Executors.newSingleThreadScheduledExecutor().also { poller = it }
        pollTask = executor.scheduleWithFixedDelay({
            if (!tunStarted) return@scheduleWithFixedDelay
            runCatching { parseTraffic(Clash.getTraffic()) }
                .getOrNull()?.let(VpnStatus::publishSpeed)
            runCatching { parseTraffic(Clash.getTotalTraffic()) }
                .getOrNull()?.let(VpnStatus::publishTotal)
        }, 0, 1, TimeUnit.SECONDS)
    }

    private fun stopTrafficPolling() {
        pollTask?.cancel(false)
        pollTask = null
        poller?.shutdownNow()
        poller = null
    }

    /** The bridge returns a JSON object such as {"up":123,"down":456}; be tolerant of anything else. */
    private fun parseTraffic(raw: String?): TrafficSample? {
        if (raw.isNullOrBlank()) return null
        val json = JSONObject(raw)
        return TrafficSample(up = json.optLong("up"), down = json.optLong("down"))
    }

    /** Releases native and Android resources without touching the published [VpnState]. */
    private fun teardown() {
        stopTrafficPolling()
        if (tunStarted) {
            tunStarted = false
            runCatching { Clash.stopTun() }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun failOnMainThread(message: String) {
        Handler(mainLooper).post {
            teardown()
            VpnStatus.set(VpnState.Failed(message))
            stopSelf()
        }
    }

    /** Called when the user turns the VPN off from Android's system settings. */
    override fun onRevoke() {
        teardown()
        VpnStatus.set(VpnState.Idle)
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        teardown()
        val state = VpnStatus.state.value
        if (state is VpnState.Connecting || state is VpnState.Connected) {
            VpnStatus.set(VpnState.Idle)
        }
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val channelId = "nyanpasu_vpn"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channelId, "VPN connection", NotificationManager.IMPORTANCE_LOW)
        )
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val disconnect = PendingIntent.getService(
            this, 1,
            Intent(this, NyanpasuVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_stat_nyanpasu)
            .setContentTitle("Clash Nyanpasu")
            .setContentText("Mihomo VPN is running")
            .setContentIntent(openApp)
            .addAction(0, "Disconnect", disconnect)
            .setOngoing(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = super.onBind(intent)

    companion object {
        const val ACTION_START = "org.nyanpasu.android.vpn.START"
        const val ACTION_STOP = "org.nyanpasu.android.vpn.STOP"
        const val EXTRA_PROFILE_PATH = "profile_path"
        private const val TAG = "NyanpasuVPN"
        private const val NOTIFICATION_ID = 1001
        private const val TUN_MTU = 1500
        private const val TUN_IPV4 = "172.19.0.1"
        private const val TUN_IPV6 = "fdfe:dcba:9876::1"
        private const val DNS_IPV4 = "1.1.1.1"
    }
}
