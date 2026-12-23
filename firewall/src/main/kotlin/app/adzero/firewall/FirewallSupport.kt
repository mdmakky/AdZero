package app.adzero.firewall

import android.os.Build

/**
 * The native forwarder is built for arm64-v8a and x86_64 only (build.gradle.kts), so a 32-bit-only phone
 * runs DNS blocking alone: no firewall, and no full tunnel under Android's lockdown (owner decision, M5).
 */
object FirewallSupport {
    val available: Boolean = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
}
