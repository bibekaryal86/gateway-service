package gateway.service.proxy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class CircuitBreakerTest {
  private static final int THRESHOLD = 3;

  @Test
  void staysClosedBelowThreshold() {
    final CircuitBreaker breaker = new CircuitBreaker(THRESHOLD, Duration.ofHours(1));
    fail(breaker, THRESHOLD - 1);

    assertTrue(breaker.allowRequest());
  }

  @Test
  void successResetsFailureCount() {
    final CircuitBreaker breaker = new CircuitBreaker(THRESHOLD, Duration.ofHours(1));
    fail(breaker, THRESHOLD - 1);
    breaker.markSuccess();
    fail(breaker, THRESHOLD - 1);

    assertTrue(breaker.allowRequest());
  }

  @Test
  void lateSuccessDoesNotCloseOpenBreaker() {
    final CircuitBreaker breaker = new CircuitBreaker(THRESHOLD, Duration.ofHours(1));
    fail(breaker, THRESHOLD);
    breaker.markSuccess();

    assertFalse(breaker.allowRequest());
  }

  @Test
  void opensAtThresholdAndStaysOpenUntilTimeout() {
    final CircuitBreaker breaker = new CircuitBreaker(THRESHOLD, Duration.ofHours(1));
    fail(breaker, THRESHOLD);

    assertFalse(breaker.allowRequest());
    assertFalse(breaker.allowRequest());
    assertTrue(breaker.toString().contains("State: OPEN"));
  }

  @Test
  void halfOpensAfterTimeoutAndClosesOnSuccess() {
    final CircuitBreaker breaker = halfOpenBreaker();

    assertTrue(breaker.allowRequest());
    breaker.markSuccess();

    assertTrue(breaker.toString().contains("State: CLOSED"));
    assertTrue(breaker.allowRequest());
  }

  @Test
  void halfOpenReopensAfterRepeatedFailures() {
    final CircuitBreaker breaker = halfOpenBreaker();
    fail(breaker, THRESHOLD);

    assertTrue(breaker.toString().contains("State: OPEN"));
  }

  @Test
  void halfOpenLimitsTrialRequests() {
    final CircuitBreaker breaker = halfOpenBreaker();
    for (int i = 0; i < THRESHOLD; i++) {
      assertTrue(breaker.allowRequest());
    }

    assertTrue(breaker.toString().contains("State: OPEN"));
  }

  // the call that notices the elapsed timeout is itself rejected, the next one is a trial
  private static CircuitBreaker halfOpenBreaker() {
    final CircuitBreaker breaker = new CircuitBreaker(THRESHOLD, Duration.ZERO);
    fail(breaker, THRESHOLD);
    assertFalse(breaker.allowRequest());
    assertTrue(breaker.toString().contains("State: HALF_OPEN"));
    return breaker;
  }

  private static void fail(final CircuitBreaker breaker, final int times) {
    for (int i = 0; i < times; i++) {
      breaker.markFailure();
    }
  }
}
