package sighteaddons

/**
 * Hypixel's own ticks since this client connected, counted off the ping it sends on every one.
 *
 * Unlike wall-clock time this does not grow while the server lags. Only differences between two readings
 * mean anything, so it is never reset. Written by the network thread alone.
 */
object ServerTicks {
    @Volatile
    var count: Long = 0L
        private set

    fun bump() {
        count++
    }
}
