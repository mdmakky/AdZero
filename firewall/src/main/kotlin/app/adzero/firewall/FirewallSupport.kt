package app.adzero.firewall

import android.os.Build

/**
 * The native forwarder is built for arm64-v8a and x86_64 only (build.gradle.kts), so a 32-bit-only phone
 * runs DNS blocking alone: no firewall, and no full tunnel under Android's lockdown (owner decision, M5).
 */
object FirewallSupport {
    val available: Boolean = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()

    /**
     * Hands malloc's free pages back to the OS (M5 C-3). A list compile grows the native heap to about 80 MB, and
     * the allocator kept the freed pages resident: about 25-30 MB of PSS on the S20, which Android's trim
     * signals did not release. Call off the lookup path, after a compile. A no-op on 32-bit-only phones (no
     * library) and where the call fails.
     */
    fun purgeNativeHeap() {
        if (!available) return
        try {
            System.loadLibrary("adzfwd")
            nativePurge()
        } catch (e: UnsatisfiedLinkError) {
            // ponytail: memory stays as before; nothing else depends on this.
        }
    }

    @JvmStatic private external fun nativePurge()
}
