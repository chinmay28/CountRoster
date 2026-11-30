package io.github.chinmay28.countroster.core.backup

import java.util.zip.Inflater

/**
 * Reads one file out of a zip by its central directory. java.util.zip's
 * ZipInputStream can't: the Go server's bundles are stored entries with a
 * trailing data descriptor (Go's zip writer doesn't know sizes up front), and
 * ZipInputStream refuses "STORED entries with EXT descriptor". The central
 * directory always has the sizes, which is what the TS unzip reads too.
 */
internal object ZipReader {
    private const val EOCD = 0x06054b50
    private const val CEN = 0x02014b50
    private const val LOC = 0x04034b50

    /** The bytes of [name], null if the archive has no such entry; throws on a non-zip. */
    fun read(data: ByteArray, name: String): ByteArray? {
        val eocd = findEocd(data) ?: throw IllegalArgumentException("end-of-central-directory not found")
        val count = u16(data, eocd + 10)
        var p = u32(data, eocd + 16).toInt()
        repeat(count) {
            if (p + 46 > data.size || u32(data, p).toInt() != CEN) throw IllegalArgumentException("bad central directory")
            val method = u16(data, p + 10)
            val compressed = u32(data, p + 20).toInt()
            val size = u32(data, p + 24).toInt()
            val nameLen = u16(data, p + 28)
            val extraLen = u16(data, p + 30)
            val commentLen = u16(data, p + 32)
            val local = u32(data, p + 42).toInt()
            val entryName = String(data, p + 46, nameLen, Charsets.UTF_8)
            if (entryName == name) {
                if (u32(data, local).toInt() != LOC) throw IllegalArgumentException("bad local header")
                val start = local + 30 + u16(data, local + 26) + u16(data, local + 28)
                if (start + compressed > data.size) throw IllegalArgumentException("truncated entry")
                return when (method) {
                    0 -> data.copyOfRange(start, start + compressed)
                    8 -> Inflater(true).run {
                        setInput(data, start, compressed)
                        val out = ByteArray(size)
                        var n = 0
                        while (n < size && !finished()) n += inflate(out, n, size - n)
                        end()
                        out
                    }
                    else -> throw IllegalArgumentException("unsupported zip method $method")
                }
            }
            p += 46 + nameLen + extraLen + commentLen
        }
        return null
    }

    private fun findEocd(d: ByteArray): Int? {
        var i = d.size - 22
        val stop = maxOf(0, d.size - 22 - 65_535)
        while (i >= stop) {
            if (u32(d, i).toInt() == EOCD) return i
            i--
        }
        return null
    }

    private fun u16(d: ByteArray, i: Int) = (d[i].toInt() and 0xff) or ((d[i + 1].toInt() and 0xff) shl 8)
    private fun u32(d: ByteArray, i: Int): Long =
        (u16(d, i).toLong()) or (u16(d, i + 2).toLong() shl 16)
}
