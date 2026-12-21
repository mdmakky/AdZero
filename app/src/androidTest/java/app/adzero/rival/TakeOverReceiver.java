package app.adzero.rival;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;

/** Java on purpose: this runs in the test APK's own process, where the Kotlin runtime is missing. */
public class TakeOverReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        // With consent already granted, preparing makes this app the active VPN and revokes the other.
        setResultCode(VpnService.prepare(context) == null ? 1 : 0);
    }
}
