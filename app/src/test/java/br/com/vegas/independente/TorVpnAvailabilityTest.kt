package br.com.vegas.independente

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorVpnAvailabilityTest {
    @Test
    fun engineGateRequiresSuccessfulInitializationAndDebugBuild() {
        assertTrue(TorVpnAvailability.isIntegrated)
        assertTrue(TorVpnAvailability.statusText.contains("Tor experimental"))
        assertTrue(TorVpnAvailability.statusText.contains("vazamentos"))
        TorVpnState.markEngineInitialized(false)
        assertFalse(TorVpnAvailability.canStart())
        TorVpnState.markEngineInitialized(true)
        assertTrue(TorVpnAvailability.canStart() == BuildConfig.DEBUG)
        TorVpnState.markEngineInitialized(false)
    }
}
