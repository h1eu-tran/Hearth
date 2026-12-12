package dev.hearth.integrations.pc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

object WolSender {
    fun parseMac(mac: String): ByteArray {
        val hex = mac.replace(":", "").replace("-", "").replace(".", "").trim()
        require(hex.length == 12 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) { "Địa chỉ MAC không hợp lệ" }
        return ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun magicPacket(mac: String): ByteArray {
        val m = parseMac(mac)
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { m[it % 6] }
    }

    /** Sends the magic packet three times to the broadcast address. Only works on the home network. */
    suspend fun send(mac: String, broadcast: String = "255.255.255.255", port: Int = 9) = withContext(Dispatchers.IO) {
        val data = magicPacket(mac)
        DatagramSocket().use { s ->
            s.broadcast = true
            val addr = InetAddress.getByName(broadcast)
            repeat(3) { s.send(DatagramPacket(data, data.size, addr, port)); Thread.sleep(100) }
        }
    }
}

object Reach {
    /**
     * True when the host answers on any of the ports, either by accepting or by refusing the
     * connection (a refusal still proves the machine is on). False on timeout.
     */
    suspend fun hostUp(host: String, ports: List<Int> = listOf(7710, 3389, 445, 135), timeoutMs: Int = 800): Boolean = withContext(Dispatchers.IO) {
        ports.any { p ->
            try {
                Socket().use { it.connect(InetSocketAddress(host, p), timeoutMs) }; true
            } catch (e: java.net.ConnectException) {
                e.message?.contains("refused", true) == true
            } catch (_: Exception) { false }
        }
    }

    /** Round trip of a TCP connect, in ms, or null. Used as a ping that needs no special permission. */
    suspend fun tcpLatency(host: String, port: Int = 443, timeoutMs: Int = 2000): Int? = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        try { Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }; ((System.nanoTime() - t0) / 1_000_000).toInt() } catch (_: Exception) { null }
    }
}
