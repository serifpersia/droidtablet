package com.serifpersia.droidtablet.net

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

class RawSender {
    interface Callback {
        fun onConnected(ip: String)
        fun onDisconnected(reason: String)
    }

    private var socket: DatagramSocket? = null
    private val connected = AtomicBoolean(false)
    private val thread = HandlerThread("RawSender", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    var callback: Callback? = null

    private val sendBuf = ByteArray(2 + 8)
    private val sendBb: ByteBuffer = ByteBuffer.wrap(sendBuf).order(ByteOrder.BIG_ENDIAN)
    private val sendPacket = DatagramPacket(sendBuf, sendBuf.size)

    private class Pending(val x: Float, val y: Float, val down: Boolean)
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
                callback?.onConnected(ip)
            } catch (e: Exception) {
                Timber.e(e, "UDP connect failed")
                callback?.onDisconnected("Invalid IP or port")
            }
        }
    }

    fun disconnect() {
        handler.post {
            if (!connected.getAndSet(false)) return@post
            try { socket?.close() } catch (_: Exception) {}
            socket = null
            callback?.onDisconnected("Disconnected")
        }
    }

    fun isConnected(): Boolean = connected.get()

    fun sendAbsolute(x: Float, y: Float, down: Boolean) {
        if (!connected.get()) return
        val shouldPost = synchronized(lock) {
            val wasEmpty = pending == null
            pending = Pending(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), down)
            wasEmpty
        }
        if (shouldPost) handler.post(drain)
    }

    private fun send(p: Pending) {
        if (!connected.get()) return
        try {
            sendBb.clear()
            sendBb.put(if (p.down) TYPE_MOVE else TYPE_UP)
            sendBb.put(1)
            sendBb.putFloat(p.x)
            sendBb.putFloat(p.y)
            sendPacket.length = sendBb.position()
            socket?.send(sendPacket)
        } catch (e: Exception) {
            Timber.e(e, "UDP send failed")
        }
    }

    companion object {
        private const val TYPE_MOVE: Byte = 0x01
        private const val TYPE_UP: Byte = 0x02
    }
}
