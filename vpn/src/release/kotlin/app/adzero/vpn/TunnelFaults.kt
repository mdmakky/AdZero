package app.adzero.vpn

/** The debug build's version breaks tunnels for the device tests; this one does nothing. */
internal object TunnelFaults {
    fun check() = Unit
    fun checkBlocking() = Unit
    fun watch() = Unit
}
