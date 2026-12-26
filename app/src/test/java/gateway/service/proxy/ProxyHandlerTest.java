package gateway.service.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gateway.service.dtos.GatewayRequestDetails;
import gateway.service.support.StubUpstream;
import gateway.service.support.TestHttp;
import gateway.service.support.TestRoutes;
import gateway.service.utils.Constants;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ProxyHandlerTest {
  // enough to go over the limit, even if a new window starts in between
  private static final int MANY_REQUESTS = 5 * Constants.RL_MAX_REQUESTS;

  private StubUpstream upstream;
  private EmbeddedChannel channel;

  @BeforeEach
  void setUp() throws Exception {
    upstream = new StubUpstream();
    TestRoutes.load(upstream.baseUrl());
    channel = channelTo(upstream.baseUrl());
  }

  @AfterEach
  void tearDown() {
    channel.finishAndReleaseAll();
    upstream.close();
  }

  @Test
  void forwardsRequestWithAllowedHeadersOnly() {
    final FullHttpRequest request =
        TestHttp.request(HttpMethod.POST, "/someapi/users?id=1", "{\"a\":1}");
    request.headers().set("Authorization", "Basic abc").set("X-Not-Allowed", "secret");
    final FullHttpResponse response = send(request);

    assertEquals(HttpResponseStatus.OK, response.status());
    final StubUpstream.Received received = upstream.received().getFirst();
    assertEquals("POST", received.method());
    assertEquals("/users?id=1", received.uri());
    assertEquals("{\"a\":1}", received.body());
    assertEquals("Basic abc", received.headers().getFirst("Authorization"));
    assertFalse(received.headers().containsKey("X-Not-Allowed"));
    assertEquals(
        channel.attr(Constants.GATEWAY_REQUEST_DETAILS_KEY).get().getRequestId(),
        received.headers().getFirst(Constants.GATEWAY_REQUEST_DETAILS_KEY.name()));
  }

  @Test
  void returnsUpstreamStatusHeadersAndBody() {
    upstream.replyWith(201, "created", Map.of("Content-Type", "text/plain", "X-Custom", "value"));
    final FullHttpResponse response = get();

    assertEquals(HttpResponseStatus.CREATED, response.status());
    assertEquals("created", TestHttp.body(response));
    assertEquals("text/plain", response.headers().get(HttpHeaderNames.CONTENT_TYPE));
    assertEquals("value", response.headers().get("X-Custom"));
  }

  @Test
  void defaultsContentTypeToJson() {
    assertEquals("application/json", get().headers().get(HttpHeaderNames.CONTENT_TYPE));
  }

  @Test
  void doesNotFollowRedirects() {
    upstream.replyWith(302, "", Map.of("Location", "/elsewhere"));
    final FullHttpResponse response = get();

    assertEquals(HttpResponseStatus.FOUND, response.status());
    assertEquals("/elsewhere", response.headers().get(HttpHeaderNames.LOCATION));
    assertEquals(1, upstream.received().size());
  }

  @Test
  void returnsBadGatewayWhenUpstreamIsDown() {
    upstream.close();
    final FullHttpResponse response = get();

    assertEquals(HttpResponseStatus.BAD_GATEWAY, response.status());
    assertTrue(TestHttp.body(response).contains("Proxy Handler Error"));
  }

  @Test
  void rejectsRequestWithoutDetails() {
    channel.attr(Constants.GATEWAY_REQUEST_DETAILS_KEY).set(null);

    assertEquals(HttpResponseStatus.BAD_REQUEST, get().status());
    assertTrue(upstream.received().isEmpty());
  }

  @Test
  void circuitBreakerStopsCallingFailingUpstream() {
    upstream.replyWith(500, "{}", Map.of());
    for (int i = 0; i < Constants.CB_FAILURE_THRESHOLD; i++) {
      assertEquals(HttpResponseStatus.INTERNAL_SERVER_ERROR, get().status());
    }

    assertEquals(HttpResponseStatus.SERVICE_UNAVAILABLE, get().status());
    assertEquals(Constants.CB_FAILURE_THRESHOLD, upstream.received().size());
  }

  @Test
  void clientErrorsDoNotTripCircuitBreaker() {
    upstream.replyWith(404, "{}", Map.of());
    for (int i = 0; i <= Constants.CB_FAILURE_THRESHOLD; i++) {
      assertEquals(HttpResponseStatus.NOT_FOUND, get().status());
    }
  }

  @Test
  void connectionErrorsTripCircuitBreaker() {
    upstream.close();
    for (int i = 0; i < Constants.CB_FAILURE_THRESHOLD; i++) {
      assertEquals(HttpResponseStatus.BAD_GATEWAY, get().status());
    }

    assertEquals(HttpResponseStatus.SERVICE_UNAVAILABLE, get().status());
  }

  @ParameterizedTest
  @ValueSource(strings = {"GET", "HEAD"})
  void rejectsUnexpectedBodyWithoutTrippingCircuitBreaker(final String method) {
    for (int i = 0; i <= Constants.CB_FAILURE_THRESHOLD; i++) {
      final FullHttpResponse response =
          send(TestHttp.request(HttpMethod.valueOf(method), "/someapi/users?id=1", "{}"));

      assertEquals(HttpResponseStatus.BAD_REQUEST, response.status());
      assertTrue(TestHttp.body(response).contains("Request Body Not Allowed"));
    }
    assertTrue(upstream.received().isEmpty());

    assertEquals(HttpResponseStatus.OK, get().status());
  }

  @Test
  void usersOnTheSameNetworkHaveSeparateLimits() {
    for (long profileId = 1; profileId <= MANY_REQUESTS; profileId++) {
      assertEquals(HttpResponseStatus.OK, getAs(profileId, "10.0.0.1").status());
    }
  }

  @Test
  void userIsLimitedAcrossNetworks() {
    assertTrue(
        IntStream.range(0, MANY_REQUESTS)
            .mapToObj(i -> getAs(5L, "10.0.0." + i).status())
            .anyMatch(HttpResponseStatus.TOO_MANY_REQUESTS::equals));
  }

  @Test
  void unknownUsersAreLimitedByIpAddress() {
    for (int i = 0; i < MANY_REQUESTS; i++) {
      assertEquals(HttpResponseStatus.OK, getAs(null, "10.0.0." + i).status());
    }
    assertTrue(
        IntStream.range(0, MANY_REQUESTS)
            .mapToObj(i -> getAs(null, "10.0.1.1").status())
            .anyMatch(HttpResponseStatus.TOO_MANY_REQUESTS::equals));
  }

  private FullHttpResponse getAs(final Long profileId, final String clientIp) {
    channel.attr(Constants.VALIDATED_PROFILE_ID_KEY).set(profileId);
    channel
        .attr(Constants.GATEWAY_REQUEST_DETAILS_KEY)
        .set(
            new GatewayRequestDetails(
                HttpMethod.GET,
                "/someapi/users?id=1",
                "someapi",
                clientIp,
                upstream.baseUrl(),
                System.nanoTime()));
    return get();
  }

  @Test
  void exceptionInPipelineReturnsServerError() {
    channel.pipeline().fireExceptionCaught(new IllegalStateException("broken"));

    final FullHttpResponse response = channel.readOutbound();
    assertEquals(HttpResponseStatus.INTERNAL_SERVER_ERROR, response.status());
    assertTrue(TestHttp.body(response).contains("broken"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH"})
  void rejectsEmptyBodyWithoutTrippingCircuitBreaker(final String method) {
    for (int i = 0; i <= Constants.CB_FAILURE_THRESHOLD; i++) {
      final FullHttpResponse response =
          send(TestHttp.request(HttpMethod.valueOf(method), "/someapi/users?id=1"));

      assertEquals(HttpResponseStatus.BAD_REQUEST, response.status());
      assertTrue(TestHttp.body(response).contains("Missing Request Body"));
    }
    assertTrue(upstream.received().isEmpty());

    assertEquals(HttpResponseStatus.OK, get().status());
  }

  @Test
  void forwardsDeleteWithEmptyBody() {
    final FullHttpResponse response =
        send(TestHttp.request(HttpMethod.DELETE, "/someapi/users?id=1"));

    assertEquals(HttpResponseStatus.OK, response.status());
    assertEquals("DELETE", upstream.received().getFirst().method());
  }

  private FullHttpResponse get() {
    return send(TestHttp.request(HttpMethod.GET, "/someapi/users?id=1"));
  }

  private FullHttpResponse send(final FullHttpRequest request) {
    channel.writeInbound(request);
    return channel.readOutbound();
  }

  private static EmbeddedChannel channelTo(final String baseUrl) {
    return TestHttp.channel(
        TestHttp.details(HttpMethod.GET, "/someapi/users?id=1", "someapi", baseUrl),
        new TestHttp.KeepOpen(),
        new ProxyHandler());
  }
}
