package gateway.service.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RateLimiterTest {
  private final AtomicLong now = new AtomicLong(5000);

  @Test
  void rejectsRequestsOverTheLimitUntilWindowEnds() {
    final RateLimiter limiter = new RateLimiter(3, 1000, now::get);
    for (int i = 0; i < 3; i++) {
      assertTrue(limiter.allowRequest());
    }
    assertFalse(limiter.allowRequest());

    now.addAndGet(999);
    assertFalse(limiter.allowRequest());

    now.addAndGet(1);
    assertTrue(limiter.isExpired());
    assertTrue(limiter.allowRequest());
    assertFalse(limiter.isExpired());
  }

  @Test
  void neverRejectsSteadyRequestsBelowTheLimit() {
    final RateLimiter limiter = new RateLimiter(3, 1000, now::get);
    for (int i = 0; i < 50; i++) {
      assertTrue(limiter.allowRequest());
      now.addAndGet(500);
    }
  }

  @Test
  void enforcesLimitAcrossThreads() {
    final RateLimiter limiter = new RateLimiter(100, 1000, now::get);

    final long allowed =
        IntStream.range(0, 10_000).parallel().filter(i -> limiter.allowRequest()).count();

    assertEquals(100, allowed);
  }
}
