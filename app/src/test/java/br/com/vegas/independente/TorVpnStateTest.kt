package br.com.vegas.independente

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorVpnStateTest {
    @Test
    fun stoppedSessionCannotBeResurrectedByLateBootstrapEvent() {
        TorVpnState.setDisconnected()
        TorVpnState.setStarting(atNanos = 1L)
        TorVpnState.setBootstrapping(0, "Conectando", atNanos = 2L)
        TorVpnState.setStopping()

        TorVpnState.setBootstrapping(100, "Pronto", atNanos = 3L)
        TorVpnState.setConnected()

        assertEquals(TorVpnState.Phase.STOPPING, TorVpnState.phase)
        assertEquals("Encerrando a sessão Tor…", TorVpnState.statusText)
        TorVpnState.setDisconnected()
    }

    @Test
    fun stalledBootstrapGetsNeutralWarningAndNewProgressClearsIt() {
        TorVpnState.setDisconnected()
        TorVpnState.setStarting(atNanos = 1_000_000_000L)
        assertFalse(TorVpnState.warnIfNoProgress(nowNanos = 30_999_999_999L))

        TorVpnState.setBootstrapping(0, "Conectando", atNanos = 31_000_000_000L)
        // Repeated 0% events do not hide a stall merely because the event stream is alive.
        TorVpnState.setBootstrapping(0, "Ainda conectando", atNanos = 55_000_000_000L)
        assertFalse(TorVpnState.warnIfNoProgress(nowNanos = 60_999_999_999L))
        assertTrue(TorVpnState.warnIfNoProgress(nowNanos = 61_000_000_000L))
        assertTrue(TorVpnState.statusText.contains("sem avanço"))
        assertFalse(TorVpnState.statusText.contains("%"))
        assertTrue(TorVpnState.statusText.contains("Tor ainda não está pronto"))
        assertEquals(TorVpnState.Phase.BOOTSTRAPPING, TorVpnState.phase)

        // A new same-percent event may refresh detail, but it cannot conceal the stalled state.
        TorVpnState.setBootstrapping(0, "Ainda sem avanço", "Directory unavailable", atNanos = 62_000_000_000L)
        assertTrue(TorVpnState.statusText.startsWith("Aviso:"))
        assertTrue(TorVpnState.statusText.contains("Directory unavailable"))
        assertEquals(TorVpnState.Phase.BOOTSTRAPPING, TorVpnState.phase)

        TorVpnState.setBootstrapping(5, "Obtendo consenso", atNanos = 63_000_000_000L)
        assertTrue(TorVpnState.statusText.startsWith("Conectando à rede Tor"))
        assertFalse(TorVpnState.statusText.contains("%"))
        TorVpnState.setDisconnected()
    }

    @Test
    fun officialBlockageMessageIsShownSanitizedAndNotTreatedAsConnection() {
        TorVpnState.setDisconnected()
        TorVpnState.setStarting(atNanos = 1L)
        TorVpnState.setBootstrapping(
            percent = 0,
            status = "Progress 5% connecting to relay 198.51.100.7",
            blockageMessage = "Cannot reach 203.0.113.8",
            atNanos = 2L,
        )

        val text = TorVpnState.statusText
        assertFalse(text.contains("%"))
        assertTrue(text.contains("Bloqueio informado pelo Tor"))
        assertTrue(text.contains("Cannot reach [IP redigido]"))
        assertFalse(text.contains("198.51.100.7"))
        assertFalse(text.contains("203.0.113.8"))
        assertEquals(TorVpnState.Phase.BOOTSTRAPPING, TorVpnState.phase)
        TorVpnState.setDisconnected()
    }

    @Test
    fun diagnosticTextRedactsIpv6HostsAndUrlsFromNotification() {
        TorVpnState.setDisconnected()
        TorVpnState.setStarting(atNanos = 1L)
        TorVpnState.setBootstrapping(
            percent = 4,
            status = "Trying [2001:db8::8]:9001 via relay.example.onion",
            blockageMessage = "Cannot reach https://bridge.example.org/private/path",
            atNanos = 2L,
        )

        val text = TorVpnState.statusText
        assertTrue(text.contains("[IP redigido]"))
        assertTrue(text.contains("[host redigido]"))
        assertTrue(text.contains("[endereço redigido]"))
        assertFalse(text.contains("2001:db8::8"))
        assertFalse(text.contains("relay.example.onion"))
        assertFalse(text.contains("bridge.example.org"))
        assertFalse(text.contains("/private/path"))
        TorVpnState.setDisconnected()
    }

    @Test
    fun noProgressWarningNeverFailsDisconnectsOrClaimsConnected() {
        TorVpnState.setDisconnected()
        TorVpnState.setStarting(atNanos = 10_000_000_000L)

        assertTrue(TorVpnState.warnIfNoProgress(nowNanos = 40_000_000_000L))
        assertEquals(TorVpnState.Phase.STARTING, TorVpnState.phase)
        assertFalse(TorVpnState.statusText.contains("conectado"))
        assertTrue(TorVpnState.statusText.contains("não será encerrada automaticamente"))
        TorVpnState.setDisconnected()
    }

    @Test
    fun failureDetailsAreSanitizedBeforeUiExposure() {
        TorVpnState.setDisconnected()
        TorVpnState.setFailed("Falha ao conectar https://203.0.113.8/bridge relay.example.org")

        val text = TorVpnState.statusText
        assertFalse(text.contains("203.0.113.8"))
        assertFalse(text.contains("relay.example.org"))
        assertFalse(text.contains("/bridge"))
        assertTrue(text.contains("[endereço redigido]"))
        assertTrue(text.contains("[host redigido]"))
        TorVpnState.setDisconnected()
    }

    @Test
    fun connectedStateDoesNotRegressOnLateNonReadyEvent() {
        TorVpnState.setDisconnected()
        TorVpnState.setStarting(atNanos = 1L)
        TorVpnState.setConnected()

        TorVpnState.setBootstrapping(0, "Conectando", atNanos = 2L)

        assertEquals(TorVpnState.Phase.CONNECTED, TorVpnState.phase)
        assertTrue(TorVpnState.statusText.contains("Tor está pronto"))
        assertFalse(TorVpnState.statusText.contains("%"))
        TorVpnState.setDisconnected()
    }
}
