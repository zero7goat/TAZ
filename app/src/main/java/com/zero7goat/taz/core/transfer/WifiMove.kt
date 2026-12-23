package com.zero7goat.taz.core.transfer

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Why a move over Wi-Fi stopped, in words for the user. */
class MoveException(val userMessage: String) : IOException(userMessage)

/** What the old phone's QR code holds: where it can be reached on this network, and a one-time secret. */
class MoveInvite(val addresses: List<String>, val port: Int, val secret: ByteArray) {
    fun encode(): String {
        val bytes = java.io.ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeByte(addresses.size)
            addresses.forEach { a -> a.split('.').forEach { writeByte(it.toInt()) } }
            writeShort(port)
            write(secret)
        }
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray())
    }

    /** Never shows the secret. */
    override fun toString() = "MoveInvite(hidden)"

    companion object {
        private const val PREFIX = "TAZMOVE1:"
        const val SECRET_BYTES = 32
        const val MAX_ADDRESSES = 4

        /** Null when [text] is not a TAZ move code. */
        fun decode(text: String): MoveInvite? {
            if (!text.trim().startsWith(PREFIX)) return null
            return try {
                val data = DataInputStream(Base64.getUrlDecoder().decode(text.trim().removePrefix(PREFIX)).inputStream())
                val count = data.readUnsignedByte()
                if (count !in 1..MAX_ADDRESSES) return null
                val addresses = List(count) { List(4) { data.readUnsignedByte() }.joinToString(".") }
                val port = data.readUnsignedShort()
                val secret = ByteArray(SECRET_BYTES).also { data.readFully(it) }
                if (port == 0 || data.read() >= 0) null else MoveInvite(addresses, port, secret)
            } catch (e: IllegalArgumentException) {
                null
            } catch (e: IOException) {
                null
            }
        }
    }
}

/**
 * The connection between two phones on the same Wi-Fi or hotspot. No server is involved.
 *
 * The secret in the QR code proves to each phone that it talks to the other one (HMAC over both
 * hellos). Each move also makes a fresh key pair on both sides (ECDH, P-256), so someone who
 * photographed the QR code and recorded the Wi-Fi traffic still can't read it afterwards. The result
 * is the passphrase of a normal encrypted TAZ backup, which is what travels.
 */
class MoveLink private constructor(private val socket: Socket, private val keys: Keys) {
    private val input = DataInputStream(socket.getInputStream().buffered(64 * 1024))
    private val output = DataOutputStream(socket.getOutputStream().buffered(64 * 1024))

    /** The one-time passphrase for the backup on this connection. The caller wipes it. */
    fun passphrase(): CharArray = Base64.getEncoder().encodeToString(keys.data).toCharArray()

    // ---------- the old phone ----------

    /** Tells the other phone roughly how much is coming (only for its progress bar), then returns where to write it. */
    fun startSending(about: Long): OutputStream {
        output.writeLong(about)
        output.flush()
        return FramedOutput(output)
    }

    /** Waits until the other phone has saved everything. */
    fun awaitSaved() {
        socket.soTimeout = SAVE_TIMEOUT_MS
        val status: Int
        val tag = ByteArray(TAG_BYTES)
        try {
            status = input.readUnsignedByte()
            input.readFully(tag)
        } catch (e: IOException) {
            throw MoveException("The new phone didn't confirm that everything arrived. Check it before removing anything here.")
        }
        if (!MessageDigest.isEqual(tag, keys.tag("saved$status"))) throw MoveException(NOT_THE_OTHER_PHONE)
        if (status != SAVED) throw MoveException("The new phone couldn't save the data. The message on it says why.")
    }

    // ---------- the new phone ----------

    fun startReceiving(): Pair<Long, InputStream> {
        socket.soTimeout = RECEIVE_TIMEOUT_MS
        val about = input.readLong()
        return about.coerceAtLeast(0) to FramedInput(input)
    }

    fun confirm(saved: Boolean) {
        val status = if (saved) SAVED else 0
        output.writeByte(status)
        output.write(keys.tag("saved$status"))
        output.flush()
    }

    fun close() {
        try {
            socket.close()
        } catch (e: IOException) {
            // Already gone.
        }
    }

    private class Keys(val data: ByteArray, private val confirm: ByteArray) {
        fun tag(text: String) = hmac(confirm, text.toByteArray())
    }

    companion object {
        private const val SAVED = 1
        private const val TAG_BYTES = 32
        private const val NONCE_BYTES = 32
        private const val HELLO_TIMEOUT_MS = 10_000
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val RECEIVE_TIMEOUT_MS = 120_000
        private const val SAVE_TIMEOUT_MS = 15 * 60_000
        private const val NOT_THE_OTHER_PHONE = "That isn't the phone with this code. Start again with a new code."

        /** This phone's addresses on Wi-Fi or its own hotspot. Mobile data and VPNs are left out. */
        fun localAddresses(): List<String> = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") }
                .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("ap") || it.name.startsWith("swlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .filter { it is Inet4Address && isLocal(it) }
                .mapNotNull { it.hostAddress }
                .distinct()
                .take(MoveInvite.MAX_ADDRESSES)
        } catch (e: IOException) {
            emptyList()
        }

        private fun isLocal(address: InetAddress) = address.isSiteLocalAddress || address.isLinkLocalAddress

        /** Waits on [server] for the phone that scanned the code; everyone else is turned away. */
        fun accept(server: ServerSocket, secret: ByteArray, allowed: (InetAddress) -> Boolean = ::isLocal): MoveLink {
            while (true) {
                val socket = server.accept() // closing the server ends the wait
                try {
                    if (!allowed(socket.inetAddress)) throw MoveException(NOT_THE_OTHER_PHONE)
                    return MoveLink(socket, shakeHands(socket, secret, isOldPhone = true))
                } catch (e: Exception) {
                    runCatching { socket.close() }
                }
            }
        }

        /** Connects to the phone that shows [invite]. Only addresses on a local network are tried. */
        fun connect(invite: MoveInvite, opened: (Socket) -> Unit = {}, allowed: (InetAddress) -> Boolean = ::isLocal): MoveLink {
            for (text in invite.addresses) {
                val address = InetAddress.getByAddress(text.split('.').map { it.toInt().toByte() }.toByteArray())
                if (!allowed(address)) continue
                val socket = Socket()
                opened(socket)
                try {
                    socket.connect(InetSocketAddress(address, invite.port), CONNECT_TIMEOUT_MS)
                } catch (e: IOException) {
                    runCatching { socket.close() }
                    continue
                }
                try {
                    return MoveLink(socket, shakeHands(socket, invite.secret, isOldPhone = false))
                } catch (e: Exception) {
                    runCatching { socket.close() }
                    throw if (e is MoveException) e else MoveException(NOT_THE_OTHER_PHONE)
                }
            }
            throw MoveException(
                "Couldn't reach the old phone, so nothing was changed. Let it show a new code and put both phones on the same Wi-Fi, or turn on the hotspot of one and connect the other to it. " +
                    "A VPN or a guest Wi-Fi can also block this."
            )
        }

        private fun shakeHands(socket: Socket, secret: ByteArray, isOldPhone: Boolean): Keys {
            socket.tcpNoDelay = true
            socket.soTimeout = HELLO_TIMEOUT_MS
            // Read directly: nothing after the hellos may be swallowed by a buffer.
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
            val mine = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) } + pair.public.encoded

            fun send(bytes: ByteArray) {
                output.write(byteArrayOf((bytes.size shr 8).toByte(), bytes.size.toByte()) + bytes)
                output.flush()
            }
            fun receive(): ByteArray {
                val size = input.readUnsignedShort()
                if (size !in TAG_BYTES..1024) throw MoveException(NOT_THE_OTHER_PHONE)
                return ByteArray(size).also { input.readFully(it) }
            }

            val theirs: ByteArray
            if (isOldPhone) {
                theirs = receive()
                send(mine)
            } else {
                send(mine)
                theirs = receive()
            }
            val old = if (isOldPhone) mine else theirs
            val new = if (isOldPhone) theirs else mine
            fun proof(role: String) = hmac(secret, role.toByteArray(), sized(new), sized(old))
            fun check(role: String) {
                if (!MessageDigest.isEqual(receive(), proof(role))) throw MoveException(NOT_THE_OTHER_PHONE)
            }
            if (isOldPhone) {
                send(proof("old"))
                check("new")
            } else {
                check("old")
                send(proof("new"))
            }
            // Only now is the other key used: it is known to come from the phone with the code.
            val theirKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(theirs.copyOfRange(NONCE_BYTES, theirs.size)))
            val shared = KeyAgreement.getInstance("ECDH").run {
                init(pair.private)
                doPhase(theirKey, true)
                generateSecret()
            }
            val session = hmac(secret, "session".toByteArray(), sized(shared), sized(new), sized(old))
            shared.fill(0)
            return Keys(data = hmac(session, "data".toByteArray()), confirm = hmac(session, "confirm".toByteArray()))
        }

        private fun sized(bytes: ByteArray) = byteArrayOf((bytes.size shr 8).toByte(), bytes.size.toByte()) + bytes

        private fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            parts.forEach(::update)
            doFinal()
        }
    }
}

/** Lets a stream of unknown length end while the connection stays open: length + bytes, 0 at the end. */
internal class FramedOutput(private val out: DataOutputStream) : OutputStream() {
    private var ended = false

    override fun write(b: Int) = write(byteArrayOf(b.toByte()))

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len == 0) return
        out.writeInt(len)
        out.write(b, off, len)
    }

    override fun flush() = out.flush()

    override fun close() {
        if (ended) return
        ended = true
        out.writeInt(0)
        out.flush()
    }
}

internal class FramedInput(private val input: DataInputStream) : InputStream() {
    private var left = 0
    private var ended = false

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (left == 0 && !ended) {
            left = input.readInt()
            if (left < 0) throw IOException("Bad frame")
            ended = left == 0
        }
        if (ended) return -1
        val n = input.read(b, off, minOf(len, left))
        if (n < 0) throw java.io.EOFException()
        left -= n
        return n
    }

    override fun close() = Unit // the connection is still needed to confirm
}
