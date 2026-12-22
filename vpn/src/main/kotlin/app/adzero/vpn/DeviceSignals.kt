package app.adzero.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** True while the screen is on. Starts with the current state. */
internal fun screenOn(context: Context): Flow<Boolean> = broadcasts(
    context,
    IntentFilter().apply {
        addAction(Intent.ACTION_SCREEN_ON)
        addAction(Intent.ACTION_SCREEN_OFF)
    },
    initial = context.getSystemService(PowerManager::class.java).isInteractive,
) { it.action == Intent.ACTION_SCREEN_ON }

/** Emits on every app install, removal or update, so the firewall's UID map is rebuilt. */
internal fun packageChanges(context: Context): Flow<Unit> = broadcasts(
    context,
    IntentFilter().apply {
        addAction(Intent.ACTION_PACKAGE_ADDED)
        addAction(Intent.ACTION_PACKAGE_REMOVED)
        addAction(Intent.ACTION_PACKAGE_REPLACED)
        addDataScheme("package")
    },
    initial = null,
) { }

/** Registered at runtime while collected; these are system broadcasts, so a non-exported receiver gets them. */
private fun <T> broadcasts(context: Context, filter: IntentFilter, initial: T?, map: (Intent) -> T): Flow<T> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            trySend(map(intent))
        }
    }
    ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    if (initial != null) trySend(initial)
    awaitClose { context.unregisterReceiver(receiver) }
}
