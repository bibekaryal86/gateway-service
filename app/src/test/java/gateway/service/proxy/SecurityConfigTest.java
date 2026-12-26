package gateway.service.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gateway.service.support.StubConnector;
import gateway.service.support.TestHttp;
import gateway.service.support.TestRoutes;
import gateway.service.utils.Constants;
import io.github.bibekaryal86.shdsvc.Secrets;
import io.github.bibekaryal86.shdsvc.dtos.AuthToken;
import io.github.bibekaryal86.shdsvc.helpers.CommonUtilities;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class SecurityConfigTest {
  private static final String TOKEN = "Bearer some-token";
  private static final String VALID =
      "{\"profile\":{\"id\":5,\"email\":\"user@example.com\"},\"isSuperUser\":false}";

  private StubConnector authService;
  private EmbeddedChannel channel;

  @BeforeEach
  void setUp() {
    TestRoutes.load("http://target");
    authService = new StubConnector(200, VALID);
  }

  @AfterEach
  void tearDown() {
    authService.close();
    if (channel != null) {
      channel.finishAndReleaseAll();
    }
  }

  @ParameterizedTest
  @CsvSource({
    "/someapi/public/info, someapi",
    "/basicapi/users, basicapi",
    "/authsvc/api/v1/check-permissions, authsvc"
  })
  void excludedRequestsPassUnchanged(final String uri, final String apiName) {
    final FullHttpRequest request = request(uri, "Basic original", null);
    send(request, apiName);

    assertSame(request, channel.readInbound());
    assertEquals("Basic original", request.headers().get(HttpHeaderNames.AUTHORIZATION));
    assertTrue(authService.requests().isEmpty());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "abc", "0", "-1"})
  void rejectsMissingOrInvalidAppId(final String appId) {
    send(request("/someapi/users", TOKEN, appId), "someapi");

    assertRejected(HttpResponseStatus.UNAUTHORIZED, "Missing or Malformed AppId Header");
    assertTrue(authService.requests().isEmpty());
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "Basic abc", "some-token"})
  void rejectsMissingOrMalformedToken(final String authorization) {
    send(request("/someapi/users", authorization, "7"), "someapi");

    assertRejected(HttpResponseStatus.UNAUTHORIZED, "Missing or Malformed Authorization Header");
    assertTrue(authService.requests().isEmpty());
  }

  @ParameterizedTest
  @ValueSource(strings = {Constants.TESTS_PING, Constants.TESTS_RESET, Constants.TESTS_LOGS})
  void gatewayEndpointsAreOpen(final String uri) {
    final FullHttpRequest request = request(uri, null, null);
    send(request, Constants.THIS_APP_NAME);

    assertSame(request, channel.readInbound());
    assertNull(channel.readOutbound());
    assertTrue(authService.requests().isEmpty());
  }

  @Test
  void rejectsTokenRefusedByAuthService() {
    authService.close();
    authService = new StubConnector(403, "{}");
    send(request("/someapi/users", TOKEN, "7"), "someapi");

    assertRejected(HttpResponseStatus.UNAUTHORIZED, "Invalid Authorization Header");
    assertEquals(TOKEN, authService.requests().getFirst().header("Authorization"));
  }

  @Test
  void rejectsApiWithoutCredentials() {
    send(request("/nocreds/users", TOKEN, "7"), "nocreds");

    assertRejected(HttpResponseStatus.NETWORK_AUTHENTICATION_REQUIRED, "Missing Auth Credentials");
  }

  @Test
  void replacesValidTokenWithApiCredentials() throws Exception {
    final FullHttpRequest request = request("/someapi/users", TOKEN, "7");
    send(request, "someapi");

    assertSame(request, channel.readInbound());
    assertEquals(
        CommonUtilities.getBasicAuth(TestRoutes.API_USR, TestRoutes.API_PWD),
        request.headers().get(HttpHeaderNames.AUTHORIZATION));
    assertEquals(TOKEN, request.headers().get(Constants.HEADER_X_AUTH_HEADER));
    final AuthToken token =
        Secrets.decodeAndVerify(
            request.headers().get(Constants.HEADER_X_AUTH_TOKEN), AuthToken.class);
    assertEquals("user@example.com", token.getProfile().getEmail());
    assertEquals(5L, channel.attr(Constants.VALIDATED_PROFILE_ID_KEY).get());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "{}", "{\"profile\":{\"email\":\"user@example.com\"}}"})
  void validTokenWithoutProfileIdHasNoValidatedProfile(final String authResponse) {
    authService.close();
    authService = new StubConnector(200, authResponse);
    send(request("/authsvc/users", TOKEN, "7"), "authsvc");

    assertNotNull(channel.readInbound());
    assertNull(channel.attr(Constants.VALIDATED_PROFILE_ID_KEY).get());
  }

  @Test
  void validatedProfileIsNotKeptForNextRequest() {
    send(request("/authsvc/users", TOKEN, "7"), "authsvc");
    assertEquals(5L, channel.attr(Constants.VALIDATED_PROFILE_ID_KEY).get());

    final String uri = "/someapi/public/info";
    channel
        .attr(Constants.GATEWAY_REQUEST_DETAILS_KEY)
        .set(TestHttp.details(HttpMethod.GET, uri, "someapi", "http://target"));
    channel.writeInbound(request(uri, TOKEN, "7"));

    assertNull(channel.attr(Constants.VALIDATED_PROFILE_ID_KEY).get());
  }

  @Test
  void authServiceKeepsBearerToken() {
    final FullHttpRequest request = request("/authsvc/users", TOKEN, "7");
    send(request, "authsvc");

    assertSame(request, channel.readInbound());
    assertEquals(TOKEN, request.headers().get(HttpHeaderNames.AUTHORIZATION));
    assertEquals(1, authService.requests().size());
  }

  private void send(final FullHttpRequest request, final String apiName) {
    channel =
        TestHttp.channel(
            TestHttp.details(request.method(), request.uri(), apiName, "http://target"),
            new SecurityConfig());
    channel.writeInbound(request);
  }

  private void assertRejected(final HttpResponseStatus status, final String message) {
    final FullHttpResponse response = channel.readOutbound();
    assertEquals(status, response.status());
    assertTrue(TestHttp.body(response).contains(message));
    assertNull(channel.readInbound());
  }

  private static FullHttpRequest request(
      final String uri, final String authorization, final String appId) {
    final FullHttpRequest request = TestHttp.request(HttpMethod.GET, uri);
    if (authorization != null) {
      request.headers().set(HttpHeaderNames.AUTHORIZATION, authorization);
    }
    if (appId != null) {
      request.headers().set(Constants.HEADER_X_AUTH_APPID, appId);
    }
    return request;
  }
}
