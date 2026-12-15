@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import androidx.media3.datasource.DataSource
import java.io.InterruptedIOException

/** Offline fixture: block actual MP4 reads at two points, leaving subtitle reads alone. */
class SlowSource(private val upstream: DataSource) : DataSource by upstream {
    private var count = 0
    private var index = 0
    private val stops = intArrayOf(180000, 400000)

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (index < stops.size && count >= stops[index]) {
            index++
            try {
                Thread.sleep(8500)
            } catch (e: InterruptedException) {
                throw InterruptedIOException()
            }
        }
        return upstream.read(buffer, offset, minOf(length, 16384)).also { if (it > 0) count += it }
    }
}
