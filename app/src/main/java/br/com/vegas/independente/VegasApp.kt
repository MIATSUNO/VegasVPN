package br.com.vegas.independente

import android.app.Application

class VegasApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // A worker cannot survive process death. Never preserve a phantom in-progress request.
        CatalogRepository.recoverInterrupted(this)
        // Do not silently resume a fixture after process death; stale config may contain a test key.
        de.blinkt.openvpn.core.ProfileManager.setConntectedVpnProfileDisconnected(this)
        val staleConfig = java.io.File(cacheDir, "android.conf")
        if (staleConfig.exists() && !staleConfig.delete())
            android.util.Log.e("VegasVPN", "Unable to remove stale private VPN configuration")
        // A legacy temporary profile may be user-owned; do not delete it blindly.
        FixtureVpn.init()
        GateVpn.init()
        // Initialize the real Tor engine once per process. Failure is visible and fail-closed;
        // the app's unrelated catalog/features remain available without pretending Tor works.
        try {
            org.torproject.onionmasq.OnionMasq.init(this)
            TorVpnState.markEngineInitialized(true)
        } catch (error: Throwable) {
            TorVpnState.markEngineInitialized(false)
            TorVpnState.setFailed("Onionmasq indisponível: ${error.message ?: error.javaClass.simpleName}")
            android.util.Log.e("VegasVPN", "Onionmasq initialization failed", error)
        }
    }
}
