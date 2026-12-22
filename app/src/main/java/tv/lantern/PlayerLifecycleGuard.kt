@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Coordinates ExoPlayer session lifecycles, coroutine job cancellation, channel-zap coalescing,
 * and idempotent player release with deterministic active-player leak counters.
 */
class PlayerLifecycleGuard {
    val sessionToken = AtomicLong(0L)
    val activePlayerCount = AtomicInteger(0)
    val totalCreatedCount = AtomicInteger(0)
    val totalReleasedCount = AtomicInteger(0)

    private val jobLock = Any()
    private val playerLock = Any()

    // Track active players by reference identity and released players weakly so GC is never blocked.
    private val activePlayers: MutableSet<ExoPlayer> =
        Collections.newSetFromMap(IdentityHashMap())
    private val releasedPlayers: MutableSet<ExoPlayer> =
        Collections.newSetFromMap(WeakHashMap())

    @Volatile var retryJob: Job? = null
    @Volatile var escalationJob: Job? = null
    @Volatile var zapJob: Job? = null
    @Volatile var volumeRampJob: Job? = null

    val currentToken: Long
        get() = sessionToken.get()

    /**
     * Atomically advances [sessionToken] and cancels all prior player-scoped coroutine jobs.
     */
    fun beginSession(): Long {
        val next = sessionToken.incrementAndGet()
        cancelAllJobs()
        return next
    }

    /**
     * Returns true iff [token] matches the currently active session.
     */
    fun isCurrent(token: Long): Boolean = token > 0L && sessionToken.get() == token

    /**
     * Cancels and clears all tracked coroutine jobs (`retryJob`, `escalationJob`, `zapJob`, `volumeRampJob`).
     */
    fun cancelAllJobs() {
        val toCancel: List<Job?>
        synchronized(jobLock) {
            toCancel = listOf(retryJob, escalationJob, zapJob, volumeRampJob)
            retryJob = null
            escalationJob = null
            zapJob = null
            volumeRampJob = null
        }
        toCancel.forEach { it?.cancel() }
    }

    private fun launchScopedJob(
        scope: CoroutineScope,
        token: Long,
        getJob: () -> Job?,
        setJob: (Job?) -> Unit,
        block: suspend CoroutineScope.(Long) -> Unit,
    ): Job {
        val job =
            synchronized(jobLock) {
                getJob()?.cancel()
                val launched =
                    scope.launch(start = CoroutineStart.LAZY) {
                        val self = coroutineContext[Job]
                        try {
                            if (!isCurrent(token)) return@launch
                            block(token)
                        } finally {
                            synchronized(jobLock) {
                                if (getJob() === self) {
                                    setJob(null)
                                }
                            }
                        }
                    }
                setJob(launched)
                launched
            }
        job.start()
        return job
    }

    fun launchRetry(
        scope: CoroutineScope,
        token: Long = sessionToken.get(),
        block: suspend CoroutineScope.(Long) -> Unit,
    ): Job = launchScopedJob(scope, token, { retryJob }, { retryJob = it }, block)

    fun launchEscalation(
        scope: CoroutineScope,
        token: Long = sessionToken.get(),
        block: suspend CoroutineScope.(Long) -> Unit,
    ): Job = launchScopedJob(scope, token, { escalationJob }, { escalationJob = it }, block)

    fun launchVolumeRamp(
        scope: CoroutineScope,
        token: Long = sessionToken.get(),
        block: suspend CoroutineScope.(Long) -> Unit,
    ): Job = launchScopedJob(scope, token, { volumeRampJob }, { volumeRampJob = it }, block)

    /**
     * Coalesces rapid channel Up/Down presses by cancelling any pending zap job and only
     * executing [action] after [delayMs] elapses with no newer zap request.
     */
    fun scheduleZap(
        scope: CoroutineScope,
        delayMs: Long = 140L,
        action: () -> Unit,
    ): Job {
        val job =
            synchronized(jobLock) {
                zapJob?.cancel()
                val launched =
                    scope.launch(start = CoroutineStart.LAZY) {
                        if (delayMs > 0L) delay(delayMs)
                        val self = coroutineContext[Job]
                        synchronized(jobLock) {
                            if (zapJob === self) {
                                zapJob = null
                            }
                        }
                        action()
                    }
                zapJob = launched
                launched
            }
        job.start()
        return job
    }

    /**
     * Registers a newly created [ExoPlayer] instance for deterministic leak tracking.
     * Idempotent per instance.
     */
    fun registerPlayer(player: ExoPlayer): ExoPlayer {
        synchronized(playerLock) {
            if (!releasedPlayers.contains(player) && activePlayers.add(player)) {
                totalCreatedCount.incrementAndGet()
                activePlayerCount.incrementAndGet()
            }
        }
        return player
    }

    /**
     * Safely and idempotently releases [player]: removes [listener], disables `playWhenReady`,
     * stops playback, clears the video surface, releases resources, invokes [onCleanup], and
     * decrements [activePlayerCount] at most once per player instance.
     */
    fun safeRelease(
        player: ExoPlayer?,
        listener: Player.Listener?,
        onCleanup: () -> Unit = {},
    ) {
        if (player == null) {
            runCatching { onCleanup() }
            return
        }
        val shouldRelease =
            synchronized(playerLock) {
                if (releasedPlayers.contains(player)) {
                    false
                } else {
                    val wasTracked = activePlayers.remove(player)
                    releasedPlayers.add(player)
                    if (wasTracked) {
                        totalReleasedCount.incrementAndGet()
                        activePlayerCount.updateAndGet { (it - 1).coerceAtLeast(0) }
                    }
                    true
                }
            }
        if (!shouldRelease) return

        if (listener != null) {
            runCatching { player.removeListener(listener) }
        }
        runCatching { player.playWhenReady = false }
        runCatching { player.stop() }
        runCatching { player.clearVideoSurface() }
        runCatching { player.release() }
        runCatching { onCleanup() }
    }
}
