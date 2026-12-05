package local.budsair7

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper

/**
 * When the buds connect, open the control channel briefly to read battery and noise mode
 * (so the tile is up to date). The session closes itself after the idle timeout.
 */
class ConnectReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        val dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        Buds.init(ctx)
        if (!Buds.isOurDevice(ctx, dev)) return
        if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) {
            val pending = goAsync()
            // Give the audio profiles a moment to settle before we open RFCOMM.
            Handler(Looper.getMainLooper()).postDelayed({
                Buds.quickRefresh()
                pending.finish()
            }, 3000)
        } else if (intent.action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            Buds.budsGone()
        }
    }
}
