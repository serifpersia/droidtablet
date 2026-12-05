package com.serifpersia.droidtablet.hid

import android.app.Application
import android.content.Intent
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import timber.log.Timber
import java.io.File

class HidDeviceManager private constructor(private val app: Application) {
    private val client = GadgetServiceClient()

    suspend fun createGadget(config: GadgetConfig): String {
        if (!bindGadgetService()) return "Could not bind root service"

        client.requestCreate(config)
        RootService.unbind(client)

        return withContext(Dispatchers.IO) {
            patchSePolicy()

            try {
                withTimeout(3_000) {
                    while (!TOUCHPAD_DEVICE.exists()) delay(150)
                }
                grantAccess(TOUCHPAD_DEVICE.path)
                "HID gadget ready"
            } catch (e: TimeoutCancellationException) {
                Timber.e("Timed out waiting for ${TOUCHPAD_DEVICE.path} to appear")
                "Config exists but ${TOUCHPAD_DEVICE.path} missing. Reboot phone once to reset USB gadget (configfs teardown panics this kernel)."
            }
        }
    }

    fun grantAccess(devicePath: String) {
        val uid = app.applicationInfo.uid

        Shell.cmd("chown $uid:$uid $devicePath").exec()
        Shell.cmd("chmod 600 $devicePath").exec()
        Shell.cmd("chcon 'u:object_r:device:s0:${appCategory()}' $devicePath").exec()
    }

    fun anyMissing(): Boolean = !TOUCHPAD_DEVICE.exists()

    private suspend fun bindGadgetService(): Boolean {
        if (!client.isBound) {
            RootService.bind(Intent(app, HidGadgetService::class.java), client)
        }

        return try {
            withTimeout(5_000) {
                while (!client.isBound) delay(250)
            }
            true
        } catch (e: TimeoutCancellationException) {
            Timber.e("Gadget service did not bind in time: $e")
            false
        }
    }

    private fun patchSePolicy() {
        val prefix = RootAccess.sePolicyCommand() ?: return
        Shell.cmd("$prefix 'allow appdomain device chr_file { getattr open read write }'").exec()
    }

    private fun appCategory(): String {
        val context = Shell.cmd("stat -c %C ${app.applicationInfo.dataDir}").exec()
            .out.joinToString(separator = "").trim()
        val category = context.substringAfterLast(':')

        if (category == context) {
            Timber.w("Could not read the app's SELinux category from '$context'")
        }

        return category
    }

    companion object {
        const val TOUCHPAD_PATH = "/dev/hidg1"

        private val TOUCHPAD_DEVICE = File(TOUCHPAD_PATH)

        @Volatile
        private var instance: HidDeviceManager? = null

        fun getInstance(app: Application): HidDeviceManager =
            instance ?: synchronized(this) {
                instance ?: HidDeviceManager(app).also { instance = it }
            }
    }
}
