package com.zero7goat.taz.core.transfer

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WifiMoveTest {
    private val secret = ByteArray(32) { it.toByte() }
    private val here = "127.0.0.1"

    @Test fun inviteRoundTrip() {
        val back = MoveInvite.decode(MoveInvite(listOf("192.168.1.20", "10.0.0.255"), 54321, secret).encode())!!
        assertEquals(listOf("192.168.1.20", "10.0.0.255"), back.addresses)
        assertEquals(54321, back.port)
        assertArrayEquals(secret, back.secret)
    }

    @Test fun otherCodesAreRefused() {
        val good = MoveInvite(listOf("192.168.1.20"), 80, secret).encode()
        for (text in listOf("", "https://example.test", "TAZSHARE1:abc", "TAZMOVE1:", "TAZMOVE1:!!", good.dropLast(4), good + "AAAA")) assertNull(text, MoveInvite.decode(text))
    }

    private fun <T> onThread(block: () -> T) = CompletableFuture.supplyAsync(block)

    @Test fun everythingArrivesAndIsConfirmed() = ServerSocket(0, 4, InetAddress.getByName(here)).use { server ->
        val data = Random(1).nextBytes(3_000_000)
        val old = onThread {
            val link = MoveLink.accept(server, secret) { true }
            val key = String(link.passphrase())
            link.startSending(data.size.toLong()).use { out -> data.toList().chunked(70_001).forEach { out.write(it.toByteArray()) } }
            link.awaitSaved()
            link.close()
            key
        }
        // Someone else on the Wi-Fi gets in first, without the code.
        assertThrows(MoveException::class.java) { MoveLink.connect(MoveInvite(listOf(here), server.localPort, ByteArray(32)), allowed = { true }) }
        Socket(here, server.localPort).use { it.getOutputStream().write(ByteArray(500) { 7 }) }

        val link = MoveLink.connect(MoveInvite(listOf(here), server.localPort, secret), allowed = { true })
        val key = String(link.passphrase())
        val (about, input) = link.startReceiving()
        assertEquals(data.size.toLong(), about)
        assertArrayEquals(data, input.readBytes())
        assertEquals(-1, input.read())
        link.confirm(true)
        assertEquals(key, old.get(20, TimeUnit.SECONDS))
        assertFalse(key.isBlank())
        link.close()
    }

    @Test fun theOldPhoneHearsWhenSavingFails() = ServerSocket(0, 4, InetAddress.getByName(here)).use { server ->
        val old = onThread {
            val link = MoveLink.accept(server, secret) { true }
            link.startSending(1).use { it.write(1) }
            runCatching { link.awaitSaved() }.exceptionOrNull()
        }
        val link = MoveLink.connect(MoveInvite(listOf(here), server.localPort, secret), allowed = { true })
        link.startReceiving().second.readBytes()
        link.confirm(false)
        assertEquals(true, old.get(20, TimeUnit.SECONDS) is MoveException)
    }

    @Test fun addressesOutsideTheLocalNetworkAreNeverTried() {
        val e = assertThrows(MoveException::class.java) { MoveLink.connect(MoveInvite(listOf("8.8.8.8"), 443, secret), opened = { error("connected") }) }
        assertEquals(true, e.userMessage.startsWith("Couldn't reach"))
    }
}
