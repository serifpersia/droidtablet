package com.serifpersia.droidtablet.hid

import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import timber.log.Timber

class GadgetServiceClient : ServiceConnection {
    private var remote: Messenger? = null

    val isBound: Boolean
        get() = remote != null

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        remote = Messenger(binder)
    }

    override fun onServiceDisconnected(name: ComponentName) {
        remote = null
    }

    fun requestCreate(config: GadgetConfig) {
        val target = remote
        if (target == null) {
            Timber.w("Gadget service is not bound; dropping create request")
            return
        }

        val request = Message.obtain(null, HidGadgetService.MSG_CREATE).apply {
            data.putParcelable(HidGadgetService.KEY_CONFIG, config)
        }

        try {
            target.send(request)
        } catch (e: RemoteException) {
            Timber.e(e, "Failed to send create request to gadget service")
        }
    }
}
