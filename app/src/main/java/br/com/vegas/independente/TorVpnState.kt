package br.com.vegas.independente

import java.util.concurrent.CopyOnWriteArraySet

/** Process-local UI state. CONNECTED is emitted only after Onionmasq's ready/100 bootstrap event. */
internal object TorVpnState {
    enum class Phase { DISCONNECTED, STARTING, BOOTSTRAPPING, CONNECTED, STOPPING, FAILED }

    private const val NO_PROGRESS_WARNING_NANOS = 30_000_000_000L
    private val ipv4Pattern = Regex("(?<![0-9])(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?![0-9])")
    private val ipv6LikePattern = Regex("(?i)(?<![a-z0-9_.-])(?:[0-9a-f]{0,4}:){2,7}[0-9a-f]{0,4}(?:%[a-z0-9_.-]+)?(?![a-z0-9_.-])")
    private val urlPattern = Regex("(?i)\\b[a-z][a-z0-9+.-]*://[^\\s]+")
    private val hostnamePattern = Regex("(?i)(?<![a-z0-9_.-])(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}(?![a-z0-9_.-])")
    private val lock = Any()
    @Volatile var phase: Phase = Phase.DISCONNECTED
        private set
    @Volatile var engineInitialized: Boolean = false
        private set
    @Volatile private var detail: String = ""
    private var startingAtNanos = 0L
    private var lastBootstrapProgressAtNanos = 0L
    private var highestBootstrapPercent = -1
    private var hasBootstrapEvent = false
    private var noProgressWarningShown = false
    private var latestBootstrapStatus = ""
    private var latestBlockageMessage = ""
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    val isActive: Boolean
        get() = phase == Phase.STARTING || phase == Phase.BOOTSTRAPPING ||
            phase == Phase.CONNECTED || phase == Phase.STOPPING

    val statusText: String
        get() = synchronized(lock) {
            when (phase) {
                Phase.DISCONNECTED -> "Desconectado"
                Phase.STARTING -> detail.ifBlank { "Iniciando serviço VPN Tor…" }
                Phase.BOOTSTRAPPING -> detail.ifBlank { "Conectando à rede Tor…" }
                Phase.CONNECTED -> "Onionmasq informou bootstrap pronto (100%)."
                Phase.STOPPING -> "Encerrando a sessão Tor…"
                Phase.FAILED -> "Falha: ${detail.ifBlank { "não foi possível iniciar Tor" }}"
            }
        }

    fun markEngineInitialized(available: Boolean) { engineInitialized = available }

    fun setStarting(atNanos: Long = System.nanoTime()) = update {
        if (phase == Phase.STOPPING || phase == Phase.STARTING ||
            phase == Phase.BOOTSTRAPPING || phase == Phase.CONNECTED
        ) return@update false
        phase = Phase.STARTING
        detail = ""
        startingAtNanos = atNanos
        lastBootstrapProgressAtNanos = atNanos
        highestBootstrapPercent = -1
        hasBootstrapEvent = false
        noProgressWarningShown = false
        latestBootstrapStatus = ""
        latestBlockageMessage = ""
        true
    }

    /** Keep Tor's official blockage detail for the UI only; callers must not log raw event text. */
    fun setBootstrapping(
        percent: Int,
        status: String,
        blockageMessage: String? = null,
        atNanos: Long = System.nanoTime(),
    ) = update {
        if (phase != Phase.STARTING && phase != Phase.BOOTSTRAPPING) return@update false
        val boundedPercent = percent.coerceIn(0, 100)
        val advanced = !hasBootstrapEvent || boundedPercent > highestBootstrapPercent
        if (advanced) {
            highestBootstrapPercent = boundedPercent
            lastBootstrapProgressAtNanos = atNanos
            noProgressWarningShown = false
        }
        phase = Phase.BOOTSTRAPPING
        hasBootstrapEvent = true
        latestBootstrapStatus = sanitizeDiagnosticText(status)
        latestBlockageMessage = sanitizeDiagnosticText(blockageMessage.orEmpty())
        detail = if (noProgressWarningShown) {
            noProgressWarning(lastBootstrapProgressAtNanos, atNanos)
        } else {
            bootstrapDetail(boundedPercent)
        }
        true
    }

    fun setConnected() = update {
        if (phase != Phase.STARTING && phase != Phase.BOOTSTRAPPING && phase != Phase.CONNECTED) {
            return@update false
        }
        phase = Phase.CONNECTED
        detail = ""
        noProgressWarningShown = false
        true
    }

    fun setStopping() = set(Phase.STOPPING, "")
    fun setDisconnected() = set(Phase.DISCONNECTED, "")
    fun setFailed(message: String) = set(Phase.FAILED, sanitizeDiagnosticText(message).take(180))

    /** Warns only; it never claims the cause, declares failure, or stops the service. */
    fun warnIfNoProgress(nowNanos: Long = System.nanoTime()): Boolean = update {
        val reference = when (phase) {
            Phase.STARTING -> startingAtNanos
            Phase.BOOTSTRAPPING -> if (hasBootstrapEvent) lastBootstrapProgressAtNanos else return@update false
            else -> return@update false
        }
        val elapsedNanos = (nowNanos - reference).coerceAtLeast(0L)
        if (elapsedNanos < NO_PROGRESS_WARNING_NANOS) return@update false
        noProgressWarningShown = true
        val warning = noProgressWarning(reference, nowNanos)
        if (detail == warning) return@update false
        detail = warning
        true
    }

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }

    private fun bootstrapDetail(percent: Int): String = buildString {
        append("Bootstrap Tor: $percent%")
        if (latestBootstrapStatus.isNotBlank()) append(" — $latestBootstrapStatus")
        if (latestBlockageMessage.isNotBlank()) append(" | Bloqueio informado pelo Tor: $latestBlockageMessage")
    }

    private fun noProgressWarning(referenceNanos: Long, nowNanos: Long): String {
        val elapsedSeconds = (nowNanos - referenceNanos).coerceAtLeast(0L) / 1_000_000_000L
        val reason = if (phase == Phase.STARTING) "sem eventos de bootstrap" else
            "sem avanço desde ${highestBootstrapPercent.coerceAtLeast(0)}%"
        val blocker = latestBlockageMessage.takeIf { it.isNotBlank() }
            ?.let { " Bloqueio reportado pelo Tor: $it." }.orEmpty()
        return "Aviso: bootstrap Tor $reason há ${elapsedSeconds}s. Isso não confirma falha nem conexão; " +
            "Tor ainda não está pronto e a sessão não será encerrada automaticamente.$blocker Confira a rede."
    }

    private fun sanitizeDiagnosticText(value: String): String {
        val cleaned = value.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return urlPattern.replace(cleaned, "[endereço redigido]")
            .let { hostnamePattern.replace(it, "[host redigido]") }
            .let { ipv6LikePattern.replace(it, "[IP redigido]") }
            .let { ipv4Pattern.replace(it, "[IP redigido]") }
            .take(120)
    }

    private fun set(next: Phase, message: String) = update {
        phase = next
        detail = message
        if (next == Phase.DISCONNECTED || next == Phase.FAILED || next == Phase.STOPPING) {
            hasBootstrapEvent = false
            noProgressWarningShown = false
            latestBootstrapStatus = ""
            latestBlockageMessage = ""
        }
        true
    }

    private fun update(change: () -> Boolean): Boolean {
        val changed = synchronized(lock) { change() }
        if (changed) listeners.forEach { listener -> runCatching { listener() } }
        return changed
    }
}
