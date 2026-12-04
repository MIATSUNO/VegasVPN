package br.com.vegas.independente

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import java.lang.ref.WeakReference
import org.torproject.onionmasq.ISocketProtect

/**
 * Onionmasq callback bridge. Socket protection is delegated to Android VpnService.protect;
 * failure is returned to Onionmasq rather than silently allowing a routing loop.
 * Lifecycle pattern follows Tor Project's BSD-3-Clause-licensed VPN app (see THIRD_PARTY_NOTICES.md).
 */
internal class TorVpnServiceBinder(
    private val serviceReference: WeakReference<TorVpnService>
) : Binder(), ISocketProtect {
    override fun protect(socket: Int): Boolean = serviceReference.get()?.protect(socket) ?: false

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == IBinder.LAST_CALL_TRANSACTION) {
            serviceReference.get()?.onRevoke()
            return true
        }
        return false
    }
}
