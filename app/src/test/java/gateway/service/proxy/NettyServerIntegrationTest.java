package gateway.service.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gateway.service.support.StubConnector;
import gateway.service.support.StubUpstream;
import gateway.service.support.TestRoutes;
import gateway.service.utils.Constants;
import io.github.bibekaryal86.shdsvc.helpers.CommonUtilities;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Sends real HTTP requests through the whole pipeline, to a stub service behind the gateway. */
class NettyServerIntegrationTest {
  private static final HttpClient CLIENT =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

  private int port;
  private Thread serverThread;

  private StubUpstream upstream;
  private StubConnector authService;

  // a new server for each test, because circuit breakers and rate limiters keep state
  private void startServer() throws Exception {
    // pick on loopback: a wildcard pick can return a port another process holds on 127.0.0.1,
    // which would then receive the requests instead of the gateway
    try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
      port = socket.getLocalPort();
    }
    System.setProperty(Constants.ENV_PORT, String.valueOf(port));
    serverThread =
        Thread.ofPlatform()
            .daemon()
            .start(() -> {
              try {
                new NettyServer().start();
              } catch (InterruptedException ignored) {
                // stopped by the test
              } catch (Exception ex) {
                throw new IllegalStateException(ex);
              }
            });
    waitUntilListening();
  }

  private void stopServer() throws Exception {
    serverThread.interrupt();
    serverThread.join(5000);
    System.clearProperty(Constants.ENV_PORT);
  }

  @BeforeEach
  void setUp() throws Exception {
    upstream = new StubUpstream();
    authService = new StubConnector(200, "{\"isSuperUser\":true}");
    TestRoutes.load(upstream.baseUrl());
    startServer();
  }

  @AfterEach
  void tearDown() throws Exception {
    stopServer();
    authService.close();
    upstream.close();
  }

  @Test
  void answersPingWithoutAuth() throws Exception {
    final HttpResponse<String> response = send(request(Constants.TESTS_PING));

    assertEquals(200, response.statusCode());
    assertEquals(Constants.TESTS_PING_RESPONSE, response.body());
  }

  @Test
  void proxiesAuthenticatedRequest() throws Exception {
    upstream.replyWith(200, "{\"name\":\"café\"}", Map.of("Content-Type", "application/json"));
    final HttpResponse<String> response =
        send(
            authenticated("/someapi/users?id=1")
                .POST(HttpRequest.BodyPublishers.ofString("{\"a\":1}")));

    assertEquals(200, response.statusCode());
    assertEquals("{\"name\":\"café\"}", response.body());
    final StubUpstream.Received received = upstream.received().getFirst();
    assertEquals("/users?id=1", received.uri());
    assertEquals("{\"a\":1}", received.body());
    assertEquals(
        CommonUtilities.getBasicAuth(TestRoutes.API_USR, TestRoutes.API_PWD),
        received.headers().getFirst("Authorization"));
  }

  @Test
  void rejectsUnauthenticatedRequest() throws Exception {
    assertEquals(401, send(request("/someapi/users")).statusCode());
    assertTrue(upstream.received().isEmpty());
  }

  @Test
  void rejectsUnknownApi() throws Exception {
    assertEquals(400, send(request("/unknown/users")).statusCode());
  }

  @Test
  void answersCorsPreflightWithoutAuth() throws Exception {
    final HttpResponse<String> response =
        send(
            request("/someapi/users")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "http://spa.example")
                .header("Access-Control-Request-Method", "POST"));

    assertEquals(200, response.statusCode());
    assertEquals(
        "http://spa.example",
        response.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
    assertTrue(upstream.received().isEmpty());
  }

  @Test
  void circuitBreakerAppliesAcrossConnections() throws Exception {
    upstream.replyWith(500, "{}", Map.of());
    for (int i = 0; i < Constants.CB_FAILURE_THRESHOLD; i++) {
      assertEquals(500, send(authenticated("/someapi/users")).statusCode());
    }

    assertEquals(503, send(authenticated("/someapi/users")).statusCode());
  }

  @Test
  void rateLimiterAppliesAcrossConnections() throws Exception {
    // more than two windows can hold, sent at once
    final List<CompletableFuture<HttpResponse<String>>> responses =
        IntStream.range(0, 5 * Constants.RL_MAX_REQUESTS)
            .mapToObj(i ->
                CLIENT.sendAsync(
                    authenticated("/someapi/users").build(), HttpResponse.BodyHandlers.ofString()))
            .toList();

    final List<Integer> statuses =
        responses.stream().map(response -> response.join().statusCode()).toList();
    assertTrue(statuses.contains(200));
    assertTrue(statuses.contains(429));
  }

  private HttpRequest.Builder request(final String path) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .timeout(Duration.ofSeconds(10));
  }

  private HttpRequest.Builder authenticated(final String path) {
    return request(path)
        .header("Authorization", "Bearer some-token")
        .header(Constants.HEADER_X_AUTH_APPID, "7");
  }

  private static HttpResponse<String> send(final HttpRequest.Builder request) throws Exception {
    return CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private void waitUntilListening() throws Exception {
    final long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (true) {
      try (Socket ignored = new Socket(InetAddress.getLoopbackAddress(), port)) {
        return;
      } catch (IOException ex) {
        if (System.nanoTime() > deadline) {
          throw ex;
        }
        Thread.sleep(50);
      }
    }
  }
}
