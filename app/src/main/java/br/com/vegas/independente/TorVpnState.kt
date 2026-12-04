package br.com.vegas.independente

import java.util.concurrent.CopyOnWriteArraySet

/** Process-local UI state. CONNECTED is emitted only after Onionmasq's ready/100 bootstrap event. */
internal object TorVpnState {
    enum class Phase { DISCONNECTED, STARTING, BOOTSTRAPPING, CONNECTED, STOPPING, FAILED }

    @Volatile var phase: Phase = Phase.DISCONNECTED
        private set
    @Volatile var engineInitialized: Boolean = false
        private set
    @Volatile private var detail: String = ""
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    val isActive: Boolean
        get() = phase == Phase.STARTING || phase == Phase.BOOTSTRAPPING ||
            phase == Phase.CONNECTED || phase == Phase.STOPPING

    val statusText: String
        get() = when (phase) {
            Phase.DISCONNECTED -> "Desconectado"
            Phase.STARTING -> "Iniciando serviço VPN Tor…"
            Phase.BOOTSTRAPPING -> detail.ifBlank { "Conectando à rede Tor…" }
            Phase.CONNECTED -> "Onionmasq informou bootstrap pronto (100%)."
            Phase.STOPPING -> "Encerrando a sessão Tor…"
            Phase.FAILED -> "Falha: ${detail.ifBlank { "não foi possível iniciar Tor" }}"
        }

    fun markEngineInitialized(available: Boolean) { engineInitialized = available }
    fun setStarting() = set(Phase.STARTING, "")
    fun setBootstrapping(percent: Int, status: String) =
        set(Phase.BOOTSTRAPPING, "Bootstrap Tor: ${percent.coerceIn(0, 100)}% — $status")
    fun setConnected() = set(Phase.CONNECTED, "")
    fun setStopping() = set(Phase.STOPPING, "")
    fun setDisconnected() = set(Phase.DISCONNECTED, "")
    fun setFailed(message: String) = set(Phase.FAILED, message.take(180))

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }

    private fun set(next: Phase, message: String) {
        phase = next
        detail = message
        listeners.forEach { listener -> runCatching { listener() } }
    }
}
