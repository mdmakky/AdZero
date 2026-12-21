import org.gradle.api.JavaVersion

object AndroidVersions {
    const val COMPILE = 37
    const val COMPILE_MINOR = 1

    // 36, not 37: API 37 gates LAN access behind a runtime permission, which would
    // break upstream resolvers on the local network. Revisit in M5.
    const val TARGET = 36

    // ConnectivityManager.getConnectionOwnerUid (per-app attribution, M2) needs 29.
    const val MIN = 29

    val JAVA = JavaVersion.VERSION_17
}
