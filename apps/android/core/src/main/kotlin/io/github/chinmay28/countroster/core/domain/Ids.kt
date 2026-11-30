package io.github.chinmay28.countroster.core.domain

import java.security.SecureRandom

/**
 * UUIDv7 (RFC 9562), a port of server/internal/ids: timestamp-prefixed so ids
 * sort by creation time, monotonic within a millisecond via a 12-bit counter
 * — SQL tie-breaks on `id` rely on that, here exactly as on the server.
 */
object Ids {
    private val random = SecureRandom()
    private var lastMs = 0L
    private var counter = 0

    /** Overridable for tests; the real clock otherwise. */
    @Volatile
    var nowMillis: () -> Long = { System.currentTimeMillis() }

    fun new(): String {
        val b = ByteArray(16)
        random.nextBytes(b)
        val ms: Long
        val seq: Int
        synchronized(this) {
            var now = nowMillis()
            if (now <= lastMs) {
                now = lastMs
                counter++
                if (counter > 0x0fff) {
                    now++
                    counter = 0
                }
            } else {
                counter = ((b[6].toInt() and 0xff) shl 8 or (b[7].toInt() and 0xff)) and 0x0fff
            }
            lastMs = now
            ms = now
            seq = counter
        }
        for (i in 0..5) b[i] = (ms shr (40 - 8 * i)).toByte()
        b[6] = (0x70 or ((seq shr 8) and 0x0f)).toByte()
        b[7] = seq.toByte()
        b[8] = (0x80 or (b[8].toInt() and 0x3f)).toByte()
        val hex = b.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-" +
            "${hex.substring(16, 20)}-${hex.substring(20)}"
    }
}
