package uk.co.bedroomcodestudios.gatekeeper.vpn

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import uk.co.bedroomcodestudios.gatekeeper.data.Store

/**
 * Hears when the phone connects to or leaves the car's Bluetooth. Bluetooth connects before
 * wireless Android Auto starts, so the firewall can step aside in time for the car to link up.
 */
class CarBluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val car = Store.carBluetooth.value?.first ?: return
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        if (device?.address != car) return
        ShieldVpnService.carBluetooth = intent.action == BluetoothDevice.ACTION_ACL_CONNECTED
        ShieldVpnService.instance?.carChanged()
    }
}

data class PairedDevice(val address: String, val name: String, val looksLikeCar: Boolean)

object CarBluetooth {
    /** Devices this phone has paired with, cars first. Needs the Nearby devices permission. */
    @SuppressLint("MissingPermission")
    fun paired(context: Context): List<PairedDevice> = try {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        (adapter?.bondedDevices ?: emptySet()).map { d ->
            val cls = d.bluetoothClass?.deviceClass
            val car = cls == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || cls == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
            PairedDevice(d.address, d.name ?: d.address, car)
        }.sortedWith(compareBy({ !it.looksLikeCar }, { it.name.lowercase() }))
    } catch (e: Exception) {
        emptyList()
    }

    fun permission(): String? =
        if (Build.VERSION.SDK_INT >= 31) android.Manifest.permission.BLUETOOTH_CONNECT else null
}
