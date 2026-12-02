package org.nyanpasu.android.vpn

import android.net.VpnService

/**
 * Android VPN entry point.
 *
 * The service intentionally does not establish a TUN device yet. The next
 * integration step will connect this lifecycle to the Mihomo JNI bridge,
 * protect the core's outbound sockets, and transfer the detached TUN fd.
 */
class NyanpasuVpnService : VpnService()
