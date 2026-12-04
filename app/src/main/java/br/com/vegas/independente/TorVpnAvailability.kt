package br.com.vegas.independente

/** Experimental integration is callable only in debug builds after the native engine initialized. */
internal object TorVpnAvailability {
    const val isIntegrated: Boolean = true
    const val statusText: String =
        "Tor experimental (Onionmasq). Estado conectado só após bootstrap real. O projeto upstream alerta que podem ocorrer vazamentos; não use para tráfego sensível."

    fun canStart(): Boolean = BuildConfig.DEBUG && TorVpnState.engineInitialized
}
