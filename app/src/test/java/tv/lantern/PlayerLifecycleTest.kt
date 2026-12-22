@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerLifecycleTest {
    private fun idleMainLooper(ms: Long = 100) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    @Test
    fun rapid20xChannelZapCoalescesToFinalChannelOnly() = runBlocking {
        val guard = PlayerLifecycleGuard()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val initialized = CopyOnWriteArrayList<Int>()
        val finalDone = CompletableDeferred<Unit>()
        try {
            repeat(20) { idx ->
                val channelNumber = idx + 1
                guard.scheduleZap(scope, delayMs = 80L) {
                    val token = guard.beginSession()
                    assertTrue(guard.isCurrent(token))
                    initialized.add(channelNumber)
                    if (channelNumber == 20) {
                        finalDone.complete(Unit)
                    }
                }
                delay(5L)
            }
            finalDone.await()
            // Give a small grace window to verify no intermediate job somehow survived.
            delay(120L)
            assertEquals(listOf(20), initialized)
            assertNull(guard.zapJob)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun beginSessionCancelsAllPriorJobsAndInvalidatesStaleTokens() = runBlocking {
        val guard = PlayerLifecycleGuard()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            assertFalse(guard.isCurrent(0L))
            val token1 = guard.beginSession()
            assertEquals(1L, token1)
            assertTrue(guard.isCurrent(token1))

            val staleMutations = AtomicInteger(0)
            val retryStarted = CompletableDeferred<Unit>()
            val escalationStarted = CompletableDeferred<Unit>()
            val volumeStarted = CompletableDeferred<Unit>()

            val retryJob =
                guard.launchRetry(scope, token1) { t ->
                    retryStarted.complete(Unit)
                    delay(5_000L)
                    if (guard.isCurrent(t)) staleMutations.incrementAndGet()
                }
            val escalationJob =
                guard.launchEscalation(scope, token1) { t ->
                    escalationStarted.complete(Unit)
                    delay(5_000L)
                    if (guard.isCurrent(t)) staleMutations.incrementAndGet()
                }
            val volumeJob =
                guard.launchVolumeRamp(scope, token1) { t ->
                    volumeStarted.complete(Unit)
                    delay(5_000L)
                    if (guard.isCurrent(t)) staleMutations.incrementAndGet()
                }
            val zapJob =
                guard.scheduleZap(scope, delayMs = 5_000L) {
                    staleMutations.incrementAndGet()
                }

            retryStarted.await()
            escalationStarted.await()
            volumeStarted.await()

            val token2 = guard.beginSession()
            assertTrue(token2 > token1)
            assertFalse(guard.isCurrent(token1))
            assertTrue(guard.isCurrent(token2))

            retryJob.join()
            escalationJob.join()
            volumeJob.join()
            zapJob.join()

            assertTrue(retryJob.isCancelled)
            assertTrue(escalationJob.isCancelled)
            assertTrue(volumeJob.isCancelled)
            assertTrue(zapJob.isCancelled)
            assertNull(guard.retryJob)
            assertNull(guard.escalationJob)
            assertNull(guard.volumeRampJob)
            assertNull(guard.zapJob)
            assertEquals(0, staleMutations.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun safeReleaseIsIdempotentAndBringsActivePlayerCountToZeroWithZeroLeaks() {
        val ctx = RuntimeEnvironment.getApplication()
        val guard = PlayerLifecycleGuard()
        val listener = object : Player.Listener {}

        val renderers = DefaultRenderersFactory(ctx).setEnableDecoderFallback(true)
        val load =
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 45_000, 2_000, 4_000)
                .setTargetBufferBytes(MULTI_VIEW_TARGET_BUFFER_BYTES)
                .build()

        val player1 =
            guard.registerPlayer(
                ExoPlayer.Builder(ctx, renderers).setLoadControl(load).build().apply {
                    addListener(listener)
                    playWhenReady = true
                }
            )
        val player2 =
            guard.registerPlayer(
                ExoPlayer.Builder(ctx, renderers).setLoadControl(load).build()
            )
        // Re-registering the same instance must remain idempotent.
        guard.registerPlayer(player1)

        assertEquals(2, guard.totalCreatedCount.get())
        assertEquals(2, guard.activePlayerCount.get())
        assertEquals(0, guard.totalReleasedCount.get())

        var cleanupCount1 = 0
        guard.safeRelease(player1, listener) { cleanupCount1++ }
        idleMainLooper()
        assertEquals(1, cleanupCount1)
        assertEquals(1, guard.activePlayerCount.get())
        assertEquals(1, guard.totalReleasedCount.get())
        assertFalse(player1.playWhenReady)

        // Second release of the exact same player must not double-decrement or re-run cleanup.
        guard.safeRelease(player1, listener) { cleanupCount1++ }
        idleMainLooper()
        assertEquals(1, cleanupCount1)
        assertEquals(1, guard.activePlayerCount.get())
        assertEquals(1, guard.totalReleasedCount.get())

        var cleanupCount2 = 0
        guard.safeRelease(player2, null) { cleanupCount2++ }
        idleMainLooper()
        assertEquals(1, cleanupCount2)
        assertEquals(0, guard.activePlayerCount.get())
        assertEquals(2, guard.totalReleasedCount.get())
        assertEquals(guard.totalCreatedCount.get(), guard.totalReleasedCount.get())

        // Releasing null safely invokes cleanup without touching player counters.
        var nullCleanup = 0
        guard.safeRelease(null, null) { nullCleanup++ }
        assertEquals(1, nullCleanup)
        assertEquals(0, guard.activePlayerCount.get())
        assertEquals(2, guard.totalReleasedCount.get())
    }

    @Test
    fun multiViewRetryCapUsesExponentialBackoffAndStopsCleanlyAfterMaxRetries() {
        val policy = MultiViewRetryPolicy()
        assertEquals(4, policy.maxRetries)
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 15_000L), policy.backoffMs.toList())
        assertFalse(policy.inError)
        assertFalse(policy.exhausted)
        assertEquals(0, policy.attempts)

        val observedDelays = mutableListOf<Long>()
        repeat(4) { expectedAttempt ->
            assertEquals(expectedAttempt, policy.attempts)
            val delayMs = policy.onError()
            assertNotNull(delayMs)
            observedDelays.add(delayMs!!)
            assertTrue(policy.inError)
            assertFalse(policy.exhausted)
            assertTrue(policy.beginRetry())
            assertFalse(policy.inError)
        }
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 15_000L), observedDelays)
        assertEquals(4, policy.attempts)

        // 5th error exceeds max retries: stops cleanly, marks exhausted, refuses further auto-retries.
        assertNull(policy.onError())
        assertTrue(policy.inError)
        assertTrue(policy.exhausted)
        assertNull(policy.nextDelayMs())
        assertFalse(policy.beginRetry())
        assertEquals(4, policy.attempts)

        // Manual retry chip resets budget cleanly.
        policy.resetForManualRetry()
        assertEquals(0, policy.attempts)
        assertFalse(policy.inError)
        assertFalse(policy.exhausted)
        assertEquals(2_000L, policy.onError())

        // Ready state clears error and resets attempt counter.
        policy.onReady()
        assertEquals(0, policy.attempts)
        assertFalse(policy.inError)
        assertFalse(policy.exhausted)
    }

    @Test
    fun foregroundResumeDoesNotPrepareLocalPlayerWhileCasting() {
        val ctrl = org.robolectric.Robolectric.buildActivity(Main::class.java).setup()
        val a = ctrl.get()
        val looper = android.os.Looper.getMainLooper()
        repeat(30) {
            if (!a.initialized) {
                Thread.sleep(20)
                org.robolectric.Shadows.shadowOf(looper).idleFor(50, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        }
        assertTrue(a.initialized)
        a.p.destination = "Living Room TV"
        a.p.release()
        assertNull(a.p.player)
        ctrl.stop().start()
        org.robolectric.Shadows.shadowOf(looper).idleFor(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertNull("onStart() must not spawn a local ExoPlayer while casting", a.p.player)
    }
}
