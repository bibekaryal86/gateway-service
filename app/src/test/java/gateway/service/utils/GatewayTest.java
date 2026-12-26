package gateway.service.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.fasterxml.jackson.databind.JsonNode;
import gateway.service.support.TestHttp;
import io.github.bibekaryal86.shdsvc.helpers.CommonUtilities;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;

class GatewayTest {
  private final Logger rootLogger = (Logger) LoggerFactory.getLogger("root");
  private final Logger libraryLogger = (Logger) LoggerFactory.getLogger("io.github.bibekaryal86");
  private Level rootLevel;
  private Level libraryLevel;

  private EmbeddedChannel channel;
  private ChannelHandlerContext ctx;

  @BeforeEach
  void setUp() {
    rootLevel = rootLogger.getLevel();
    libraryLevel = libraryLogger.getLevel();
    channel = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
    ctx = channel.pipeline().firstContext();
  }

  @AfterEach
  void tearDown() {
    rootLogger.setLevel(rootLevel);
    libraryLogger.setLevel(libraryLevel);
    channel.finishAndReleaseAll();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "/", Constants.TESTS_PING})
  void answersPing(final String uri) {
    assertTrue(call(Constants.THIS_APP_NAME, uri));

    final FullHttpResponse response = channel.readOutbound();
    assertEquals(HttpResponseStatus.OK, response.status());
    assertEquals(Constants.TESTS_PING_RESPONSE, TestHttp.body(response));
    assertEquals("application/json", response.headers().get(HttpHeaderNames.CONTENT_TYPE));
    assertFalse(channel.isOpen());
  }

  @Test
  void resetRefreshesRoutes() {
    try (MockedStatic<Routes> routes = mockStatic(Routes.class)) {
      assertTrue(call(Constants.THIS_APP_NAME, Constants.TESTS_RESET));

      routes.verify(Routes::refreshRoutes);
      assertEquals(Constants.TESTS_RESET_RESPONSE, TestHttp.body(channel.readOutbound()));
    }
  }

  @Test
  void logsChangesLogLevel() throws Exception {
    rootLogger.setLevel(Level.INFO);

    assertTrue(call(Constants.THIS_APP_NAME, Constants.TESTS_LOGS + "?level=warn"));

    final JsonNode json = json(channel.readOutbound());
    assertEquals("INFO", json.get("oldLogLevel").asText());
    assertEquals("WARN", json.get("newLogLevel").asText());
    assertEquals(Level.WARN, rootLogger.getLevel());
    assertEquals(Level.WARN, libraryLogger.getLevel());
  }

  @ParameterizedTest
  @ValueSource(strings = {"INFO", "DEBUG", "WARN", "debug"})
  void logsAcceptsAllowedLevels(final String level) {
    assertTrue(call(Constants.THIS_APP_NAME, Constants.TESTS_LOGS + "?level=" + level));

    final FullHttpResponse response = channel.readOutbound();
    assertEquals(HttpResponseStatus.OK, response.status());
    assertEquals(Level.toLevel(level), rootLogger.getLevel());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "?level",
        "?level=",
        "?other=warn",
        "?level=wran",
        "?level=ERROR",
        "?level=OFF"
      })
  void logsWithoutAllowedLevelIsRejected(final String query) {
    rootLogger.setLevel(Level.INFO);

    assertTrue(call(Constants.THIS_APP_NAME, Constants.TESTS_LOGS + query));

    final FullHttpResponse response = channel.readOutbound();
    assertNotNull(response);
    assertEquals(HttpResponseStatus.BAD_REQUEST, response.status());
    assertTrue(TestHttp.body(response).contains("Missing or Invalid Log Level"));
    assertEquals(Level.INFO, rootLogger.getLevel());
  }

  @Test
  void leavesOtherRequestsAlone() {
    assertFalse(call("someapi", "/someapi/users"));
    assertFalse(call(Constants.THIS_APP_NAME, "/gatewaysvc/unknown"));
    assertNull(channel.readOutbound());
  }

  @Test
  void errorResponseHasMessageInMetadata() throws Exception {
    Gateway.sendErrorResponse(ctx, HttpResponseStatus.BAD_GATEWAY, "it failed");

    final FullHttpResponse response = channel.readOutbound();
    assertEquals(HttpResponseStatus.BAD_GATEWAY, response.status());
    assertTrue(json(response).findPath("errMsg").asText().equals("it failed"));
    assertFalse(channel.isOpen());
  }

  @Test
  void errorResponseWithoutMessageHasNoBody() {
    Gateway.sendErrorResponse(ctx, HttpResponseStatus.NOT_FOUND, "");

    final FullHttpResponse response = channel.readOutbound();
    assertEquals(HttpResponseStatus.NOT_FOUND, response.status());
    assertEquals(0, response.content().readableBytes());
  }

  @Test
  void contentLengthIsInBytes() {
    final String body = "{\"name\": \"café\"}";
    Gateway.sendResponse(body, ctx);

    final FullHttpResponse response = channel.readOutbound();
    assertEquals(body, TestHttp.body(response));
    assertContentLengthMatchesBody(response);
  }

  @Test
  void errorContentLengthIsInBytes() {
    Gateway.sendErrorResponse(ctx, HttpResponseStatus.BAD_GATEWAY, "café failed");

    final FullHttpResponse response = channel.readOutbound();
    assertTrue(TestHttp.body(response).contains("café failed"));
    assertContentLengthMatchesBody(response);
  }

  private static void assertContentLengthMatchesBody(final FullHttpResponse response) {
    assertEquals(
        response.content().readableBytes(),
        response.headers().getInt(HttpHeaderNames.CONTENT_LENGTH));
  }

  private boolean call(final String apiName, final String uri) {
    return Gateway.gatewaySvcResponse(
        TestHttp.details(HttpMethod.GET, uri, apiName, "http://target"),
        ctx,
        TestHttp.request(HttpMethod.GET, uri));
  }

  private static JsonNode json(final FullHttpResponse response) throws Exception {
    return CommonUtilities.objectMapperProvider().readTree(TestHttp.body(response));
  }
}
