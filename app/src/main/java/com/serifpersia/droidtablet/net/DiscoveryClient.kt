package com.serifpersia.droidtablet.net

import timber.log.Timber
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

class DiscoveryClient {
    interface Callback {
        fun onFound(host: String, ip: String, port: Int)
    }

    @Volatile private var running = false
    private var socket: DatagramSocket? = null
    private var thread: Thread? = null
    var callback: Callback? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread({
            try {
                val s = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(33334))
                    soTimeout = 1000
                }
                socket = s
                val buf = ByteArray(512)
                val pkt = DatagramPacket(buf, buf.size)
                while (running) {
                    try {
                        s.receive(pkt)
                        val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                        val parts = msg.split("|")
                        if (parts.size >= 3 && parts[0] == "DROIDTABLET") {
                            val port = parts[1].toIntOrNull() ?: continue
                            val host = parts[2]
                            val ip = pkt.address?.hostAddress ?: continue
                            callback?.onFound(host, ip, port)
                        }
                    } catch (_: SocketTimeoutException) {
                    } catch (e: Exception) {
                        if (running) Timber.w(e, "Discovery receive failed")
                    }
                }
            } catch (e: Exception) {
                if (running) Timber.e(e, "Discovery failed")
            } finally {
                try { socket?.close() } catch (_: Exception) {}
            }
        }, "DiscoveryClient").apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
    }
}
