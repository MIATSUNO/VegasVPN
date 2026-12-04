package br.com.vegas.independente

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import android.util.Log
import androidx.lifecycle.Observer
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import org.torproject.onionmasq.ConnectivityHandler
import org.torproject.onionmasq.OnionMasq
import org.torproject.onionmasq.events.BootstrapEvent
import org.torproject.onionmasq.events.DNSConnectivityEvent
import org.torproject.onionmasq.events.OnionmasqEvent

/**
 * Experimental full-device Tor tunnel. It only reports connected after Onionmasq emits its
 * ready-for-traffic, 100% bootstrap event. No VPN Gate/OpenVPN fallback is used.
 * Lifecycle and TUN setup are adapted from Tor Project's BSD-3-Clause-licensed VPN app.
 */
internal class TorVpnService : VpnService() {
    companion object {
        const val ACTION_START = "br.com.vegas.independente.tor.START"
        const val ACTION_STOP = "br.com.vegas.independente.tor.STOP"
        private const val TAG = "VegasTorVpn"
        private const val CHANNEL_ID = "tor_vpn_experimental"
        private const val NOTIFICATION_ID = 7301
        private const val NO_PROGRESS_CHECK_INTERVAL_MS = 15_000L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val started = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    private var boundToOnionmasq = false
    private var observerRegistered = false
    private var connectivityHandler: ConnectivityHandler? = null
    private val binder: IBinder = TorVpnServiceBinder(WeakReference(this))
    private val noProgressWatchdog = object : Runnable {
        override fun run() {
            if (stopping.get() || TorVpnState.phase == TorVpnState.Phase.CONNECTED) return
            if (TorVpnState.warnIfNoProgress()) {
                // The status may contain Tor's event diagnostics; do not copy it into logcat.
                Log.w(TAG, "Tor bootstrap has not progressed; diagnostic details omitted from logs")
                updateNotification(TorVpnState.statusText)
            }
            if (!stopping.get() && TorVpnState.phase != TorVpnState.Phase.CONNECTED) {
                mainHandler.postDelayed(this, NO_PROGRESS_CHECK_INTERVAL_MS)
            }
        }
    }
    private val eventObserver = Observer<OnionmasqEvent> { event ->
        when (event) {
            is BootstrapEvent -> {
                if (stopping.get()) return@Observer
                // Keep raw bootstrap/blockage text out of logcat: event details can include
                // network endpoints or other diagnostic data. The state layer sanitizes UI text.
                Log.i(TAG, "Tor bootstrap event: ${event.bootstrapPercent}%")
                if (event.isReadyForTraffic && event.bootstrapPercent == 100) {
                    TorVpnState.setConnected()
                } else {
                    TorVpnState.setBootstrapping(
                        event.bootstrapPercent,
                        event.bootstrapStatus,
                        event.blockageMessage,
                    )
                }
                updateNotification(TorVpnState.statusText)
            }
            is DNSConnectivityEvent -> {
                if (connectivityHandler?.isPrivateDnsEnforced() == true) {
                    fail("DNS privado do Android é incompatível com esta sessão experimental.")
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            connectivityHandler = ConnectivityHandler(this)
            connectivityHandler?.register()
            OnionMasq.bindVPNService(TorVpnService::class.java)
            boundToOnionmasq = true
            OnionMasq.setCountryCode(null) // Tor Project's default/random exit selection.
        } catch (error: Throwable) {
            Log.e(TAG, "Onionmasq initialization/binding failed; details omitted from logs")
            unbindFromOnionmasq()
            stopping.set(true)
            TorVpnState.setFailed("Falha ao inicializar Onionmasq: ${error.message ?: error.javaClass.simpleName}")
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (stopping.get()) return START_NOT_STICKY
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnel()
                return START_NOT_STICKY
            }
            ACTION_START -> Unit
            else -> return START_NOT_STICKY
        }
        // UI gating alone is not a release guard: exported VPN components can receive explicit
        // start requests from other callers. Refuse before establishing a TUN in every non-debug
        // variant, and run the usual cleanup for the service/Onionmasq binding.
        if (!BuildConfig.DEBUG) {
            fail("A integração Tor experimental só pode iniciar em builds debug.")
            return START_NOT_STICKY
        }
        if (!started.compareAndSet(false, true)) return START_NOT_STICKY
        try {
            createNotificationChannel()
            startForeground(NOTIFICATION_ID, makeNotification("Iniciando serviço VPN Tor…"))
            TorVpnState.setStarting()
            updateNotification(TorVpnState.statusText)
            mainHandler.removeCallbacks(noProgressWatchdog)
            mainHandler.postDelayed(noProgressWatchdog, NO_PROGRESS_CHECK_INTERVAL_MS)
            if (!boundToOnionmasq) error("Onionmasq não foi inicializado")
            if (connectivityHandler?.isPrivateDnsEnforced() == true) {
                error("DNS privado do Android está forçado e não pode ser encaminhado com segurança.")
            }
            OnionMasq.getEventObservable().observeForever(eventObserver)
            observerRegistered = true
            Thread({ establishAndStart() }, "VegasTor-Onionmasq").start()
        } catch (error: Throwable) {
            fail("Não foi possível iniciar: ${error.message ?: error.javaClass.simpleName}")
        }
        return START_NOT_STICKY
    }

    private fun establishAndStart() {
        var tun: ParcelFileDescriptor? = null
        try {
            if (stopping.get()) return
            val bridgeLines = getManualBridgeLines()
            val builder = Builder()
                .setSession("Las Vegas Tor experimental")
                .addRoute("0.0.0.0", 0)
                .addRoute("::", 0)
                .addAddress("169.254.42.1", 16)
                .addAddress("fc00::", 7)
                .addDnsServer("169.254.42.53")
                .addDnsServer("fe80::53")
                .allowFamily(OsConstants.AF_INET)
                .allowFamily(OsConstants.AF_INET6)
                .setMtu(1500)
            // Match upstream's bridge loop prevention: the app itself bypasses the tunnel only
            // when manual bridges are configured. The UI discloses this behavior.
            if (!bridgeLines.isNullOrBlank()) builder.addDisallowedApplication(packageName)
            tun = builder.establish() ?: error("Android não criou a interface TUN")
            Log.i(TAG, "Android TUN established; transferring descriptor to Onionmasq; Tor readiness is still pending")
            val detachedFd = tun.detachFd()
            tun.close()
            tun = null
            if (stopping.get()) {
                ParcelFileDescriptor.adoptFd(detachedFd).close()
                return
            }
            // This is the real Onionmasq entry point used upstream. It blocks until stopped/failure.
            OnionMasq.start(detachedFd, bridgeLines)
            if (!stopping.get()) fail("Onionmasq encerrou sem solicitação de desconexão.")
        } catch (error: Throwable) {
            tun?.runCatching { close() }
            if (!stopping.get()) {
                Log.e(TAG, "Tor tunnel failed; details omitted from logs")
                fail("Falha no túnel Tor: ${error.message ?: error.javaClass.simpleName}")
            }
        }
    }

    private fun getManualBridgeLines(): String? =
        getSharedPreferences("tor_vpn", MODE_PRIVATE)
            .getString("manual_bridge_lines", null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun fail(message: String) = shutdown(message)

    private fun stopTunnel() = shutdown(null)

    private fun shutdown(failure: String?) {
        if (!stopping.compareAndSet(false, true)) return
        mainHandler.removeCallbacks(noProgressWatchdog)
        if (failure == null) TorVpnState.setStopping() else TorVpnState.setFailed(failure)
        removeEventObserver()
        Thread({
            try {
                if (boundToOnionmasq) OnionMasq.stop()
            } catch (error: Throwable) {
                Log.w(TAG, "Onionmasq stop raised an error; details omitted from logs")
            } finally {
                unbindFromOnionmasq()
                mainHandler.post {
                    if (failure == null) TorVpnState.setDisconnected()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }, "VegasTor-stop").start()
    }

    private fun removeEventObserver() {
        if (observerRegistered) {
            runCatching { OnionMasq.getEventObservable().removeObserver(eventObserver) }
            observerRegistered = false
        }
    }

    private fun unbindFromOnionmasq() {
        if (boundToOnionmasq) {
            try {
                OnionMasq.unbindVPNService()
            } catch (error: Throwable) {
                Log.w(TAG, "Onionmasq unbind failed; details omitted from logs")
            } finally {
                boundToOnionmasq = false
            }
        }
        connectivityHandler?.let { runCatching { it.unregister() } }
        connectivityHandler = null
    }

    override fun onRevoke() {
        // Android revoked VPN consent; stop the engine and TUN. Never fall back to another VPN.
        stopTunnel()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(noProgressWatchdog)
        if (!stopping.get()) {
            stopping.set(true)
            removeEventObserver()
            try {
                if (boundToOnionmasq) OnionMasq.stop()
            } catch (error: Throwable) {
                Log.w(TAG, "Cleanup after service destruction failed; details omitted from logs")
            } finally {
                unbindFromOnionmasq()
                TorVpnState.setDisconnected()
            }
        }
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Tor VPN experimental", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun makeNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this, 7301, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 7302, Intent(this, TorVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Tor experimental — Las Vegas")
            .setContentText(text.take(180))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, "Desconectar", stop).build())
            .build()
    }

    private fun updateNotification(text: String) {
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, makeNotification(text))
        }.onFailure { Log.w(TAG, "Could not update VPN notification; details omitted from logs") }
    }
}
