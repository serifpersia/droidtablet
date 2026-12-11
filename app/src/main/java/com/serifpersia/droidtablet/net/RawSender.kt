package com.serifpersia.droidtablet.net

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import timber.log.Timber
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

class RawSender(private val appContext: Context) {
    interface Callback {
        fun onConnected(ip: String)
        fun onDisconnected(reason: String)
    }

    private var socket: DatagramSocket? = null
    private val connected = AtomicBoolean(false)
    private val thread = HandlerThread("RawSender", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    var callback: Callback? = null

    private var seq = 0
    private val wifiManager by lazy { appContext.getSystemService(WifiManager::class.java) }
    @Volatile private var wifiLock: WifiManager.WifiLock? = null
    @Volatile private var wifiHeld = false

    private fun acquireWifiLock() {
        try {
            if (wifiHeld) return
            @Suppress("DEPRECATION")
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            val lock = wifiManager?.createWifiLock(type, "droidtablet:udp") ?: return
            lock.setReferenceCounted(false)
            lock.acquire()
            wifiLock = lock; wifiHeld = true
        } catch (_: Exception) {}
    }

    private fun releaseWifiLock() {
        try { if (wifiHeld) { wifiLock?.release(); wifiLock = null; wifiHeld = false } } catch (_: Exception) {}
    }

    private val sendBuf = ByteArray(2 + 8 + 4)
    private val sendBb: ByteBuffer = ByteBuffer.wrap(sendBuf).order(ByteOrder.BIG_ENDIAN)
    private val sendPacket = DatagramPacket(sendBuf, sendBuf.size)

    private class Pending(val x: Float, val y: Float, val type: Byte)
    @Volatile private var lastPressed = 0
    private val lock = Any()
    private var pending: Pending? = null
    private val drain = Runnable {
        while (true) {
            val p = synchronized(lock) { pending.also { pending = null } } ?: break
            send(p)
        }
    }

    fun configureAndConnect(ip: String, port: Int) {
        handler.post {
            try {
                val address = InetSocketAddress(InetAddress.getByName(ip), port)
                val s = DatagramSocket()
                try { s.trafficClass = 0x10 } catch (_: Exception) {}
                try { s.sendBufferSize = 16 * 1024 } catch (_: Exception) {}
                try { s.connect(address) } catch (_: Exception) {}
                socket = s
                connected.set(true)
                acquireWifiLock()
                callback?.onConnected(ip)
            } catch (e: Exception) {
                Timber.e(e, "UDP connect failed")
                releaseWifiLock()
                callback?.onDisconnected("Invalid IP or port")
            }
        }
    }

    fun disconnect() {
        handler.post {
            if (!connected.getAndSet(false)) return@post
            try { socket?.close() } catch (_: Exception) {}
            socket = null
            releaseWifiLock()
            callback?.onDisconnected("Disconnected")
        }
    }

    fun isConnected(): Boolean = connected.get()

    fun sendAbsolute(x: Float, y: Float, down: Boolean) {
        if (!connected.get()) return
        val shouldPost = synchronized(lock) {
            val wasEmpty = pending == null
            pending = Pending(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), if (down) TYPE_MOVE else TYPE_UP)
            wasEmpty
        }
        if (shouldPost) handler.post(drain)
    }

    fun sendButton(button: Int, x: Float, y: Float) {
        if (!connected.get()) return
        val type: Byte = when (button) {
            0x01 -> { lastPressed = 1; TYPE_LEFT_DOWN }
            0x02 -> { lastPressed = 2; TYPE_RIGHT_DOWN }
            0x00 -> if (lastPressed == 2) TYPE_RIGHT_UP else TYPE_LEFT_UP
            else -> return
        }
        val p = Pending(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), type)
        handler.post { send(p) }
    }

    private fun send(p: Pending) {
        if (!connected.get()) return
        try {
            sendBb.clear()
            sendBb.put(p.type)
            sendBb.put(1)
            sendBb.putFloat(p.x)
            sendBb.putFloat(p.y)
            sendBb.putInt(seq++)
            sendPacket.length = sendBb.position()
            socket?.send(sendPacket)
        } catch (e: Exception) {
            Timber.e(e, "UDP send failed")
        }
    }

    companion object {
        private const val TYPE_MOVE: Byte = 0x01
        private const val TYPE_UP: Byte = 0x02
        private const val TYPE_LEFT_DOWN: Byte = 0x03
        private const val TYPE_LEFT_UP: Byte = 0x04
        private const val TYPE_RIGHT_DOWN: Byte = 0x05
        private const val TYPE_RIGHT_UP: Byte = 0x06
    }
}
