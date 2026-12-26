package gateway.service.proxy;

import java.util.Date;
import java.util.function.LongSupplier;

/** Fixed window rate limiter, safe for use from multiple threads. */
public class RateLimiter {
  private final int maxRequests;
  private final long timeWindowMillis;
  private final LongSupplier clock;

  private long requestCount = 0;
  private long windowStartTime;

  public RateLimiter(final int maxRequests, final long timeWindowMillis) {
    this(maxRequests, timeWindowMillis, System::currentTimeMillis);
  }

  RateLimiter(final int maxRequests, final long timeWindowMillis, final LongSupplier clock) {
    this.maxRequests = maxRequests;
    this.timeWindowMillis = timeWindowMillis;
    this.clock = clock;
    this.windowStartTime = clock.getAsLong();
  }

  public synchronized boolean allowRequest() {
    if (isExpired()) {
      requestCount = 0;
      windowStartTime = clock.getAsLong();
    }

    if (requestCount >= maxRequests) {
      return false;
    }
    requestCount++;
    return true;
  }

  public synchronized boolean isExpired() {
    return clock.getAsLong() - windowStartTime >= timeWindowMillis;
  }

  @Override
  public synchronized String toString() {
    return "RateLimiter: [ "
        + "Request Count: "
        + requestCount
        + ", Window Start Time: "
        + new Date(windowStartTime)
        + " ]";
  }
}
