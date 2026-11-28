package ua.jenchen.saveshelf.data.saves.identify

import java.io.EOFException
import java.io.InputStream

// InputStream.readNBytes(int) needs Android 13 and skipNBytes Android 14; the app runs on Android 10+.

/** Reads up to [count] bytes, fewer only at the end of the stream. */
internal fun InputStream.readUpTo(count: Int): ByteArray {
    val buffer = ByteArray(count)
    var read = 0
    while (read < count) {
        val n = read(buffer, read, count - read)
        if (n < 0) break
        read += n
    }
    return if (read == count) buffer else buffer.copyOf(read)
}

/** Skips exactly [count] bytes or throws at the end of the stream. */
internal fun InputStream.skipFully(count: Long) {
    var left = count
    while (left > 0) {
        val skipped = skip(left)
        if (skipped > 0) {
            left -= skipped
        } else {
            if (read() < 0) throw EOFException()
            left--
        }
    }
}
