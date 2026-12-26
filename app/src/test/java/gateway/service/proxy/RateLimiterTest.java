package gateway.service.proxy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RateLimiterTest {

  @Test
  void rejectsRequestsOverTheLimit() {
    final RateLimiter limiter = new RateLimiter(3, 3_600_000);

    for (int i = 0; i < 3; i++) {
      assertTrue(limiter.allowRequest());
    }
    assertFalse(limiter.allowRequest());
    assertFalse(limiter.allowRequest());
    assertTrue(limiter.toString().contains("Request Count: 3"));
  }

  @Test
  void allowsRequestsAgainAfterTheWindow() throws Exception {
    final RateLimiter limiter = new RateLimiter(1, 500);
    assertTrue(limiter.allowRequest());
    assertFalse(limiter.allowRequest());

    Thread.sleep(600);

    assertTrue(limiter.allowRequest());
  }
}
