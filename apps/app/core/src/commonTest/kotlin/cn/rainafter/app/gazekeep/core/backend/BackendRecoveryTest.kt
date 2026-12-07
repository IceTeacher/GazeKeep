package cn.rainafter.app.gazekeep.core.backend

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class BackendRecoveryTest {
  @Test
  fun followsBoundedBackoffSequenceAndRateLimitsAfterMaxAttempts() {
    val expectedDelays = listOf(1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 30_000L)
    expectedDelays.forEachIndexed { index, expectedDelay ->
      val state = BackendRecoveryPolicy.nextStep(failedAttempts = index, reason = "bind_failed")
      val reconnecting = assertIs<BackendRecoveryState.Reconnecting>(state)
      assertEquals(index + 1, reconnecting.attempt)
      assertEquals(expectedDelay, reconnecting.nextDelayMs)
      assertEquals("bind_failed", reconnecting.reason)
    }

    val limited = BackendRecoveryPolicy.nextStep(
      failedAttempts = BackendRecoveryPolicy.MAX_CONSECUTIVE_ATTEMPTS,
      reason = "bind_failed",
    )
    val rateLimited = assertIs<BackendRecoveryState.RateLimited>(limited)
    assertEquals("bind_failed", rateLimited.reason)
    assertEquals(BackendRecoveryPolicy.MAX_CONSECUTIVE_ATTEMPTS, rateLimited.failedAttempts)
  }
}
