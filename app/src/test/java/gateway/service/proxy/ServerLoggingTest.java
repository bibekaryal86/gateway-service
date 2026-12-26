package gateway.service.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import gateway.service.dtos.GatewayRequestDetails;
import gateway.service.support.TestHttp;
import gateway.service.support.TestRoutes;
import gateway.service.utils.Constants;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ServerLoggingTest {
  private EmbeddedChannel channel;

  @BeforeEach
  void setUp() {
    TestRoutes.load("http://target");
    channel = channelFrom("10.1.2.3");
  }

  @AfterEach
  void tearDown() {
    channel.finishAndReleaseAll();
  }

  @ParameterizedTest
  @CsvSource({
    "/someapi/api/v1/users, someapi",
    "/someapi/users?next=/a/b, someapi",
    "/someapi?id=1, someapi",
    "/someapi, someapi",
    "/, gatewaysvc",
    "'', gatewaysvc"
  })
  void storesRequestDetailsAndPassesRequestOn(final String uri, final String apiName) {
    final FullHttpRequest request = TestHttp.request(HttpMethod.GET, uri);
    channel.writeInbound(request);

    final GatewayRequestDetails details = channel.attr(Constants.GATEWAY_REQUEST_DETAILS_KEY).get();
    assertEquals(apiName, details.getApiName());
    assertEquals("10.1.2.3", details.getClientId());
    assertEquals("http://target", details.getTargetBaseUrl());
    assertEquals(HttpMethod.GET, details.getRequestMethod());
    assertSame(request, channel.readInbound());
  }

  @Test
  void usesWholeIpv6AddressAsClientId() {
    channel = channelFrom("2001:db8::1");
    channel.writeInbound(TestHttp.request(HttpMethod.GET, "/someapi"));

    assertEquals(
        "2001:db8:0:0:0:0:0:1",
        channel.attr(Constants.GATEWAY_REQUEST_DETAILS_KEY).get().getClientId());
  }

  @ParameterizedTest
  @CsvSource({
    // client ip and load balancer ip, as added by App Engine
    "'203.0.113.10, 198.51.100.5', 203.0.113.10",
    // the leading value is sent by the client, so it must not be used
    "'1.1.1.1, 203.0.113.10, 198.51.100.5', 203.0.113.10",
    "'203.0.113.10,198.51.100.5', 203.0.113.10",
    "203.0.113.10, 203.0.113.10",
    "'2001:db8::1, 198.51.100.5', 2001:db8::1",
    "'', 10.1.2.3",
    "',', 10.1.2.3"
  })
  void prefersForwardedClientIp(final String forwardedFor, final String expected) {
    final FullHttpRequest request = TestHttp.request(HttpMethod.GET, "/someapi");
    request.headers().set("X-Forwarded-For", forwardedFor);
    channel.writeInbound(request);

    assertEquals(expected, channel.attr(Constants.GATEWAY_REQUEST_DETAILS_KEY).get().getClientId());
  }

  @Test
  void combinesRepeatedForwardedHeaders() {
    final FullHttpRequest request = TestHttp.request(HttpMethod.GET, "/someapi");
    request.headers().add("X-Forwarded-For", "1.1.1.1");
    request.headers().add("X-Forwarded-For", "203.0.113.10, 198.51.100.5");
    channel.writeInbound(request);

    assertEquals(
        "203.0.113.10", channel.attr(Constants.GATEWAY_REQUEST_DETAILS_KEY).get().getClientId());
  }

  private static EmbeddedChannel channelFrom(final String address) {
    return new EmbeddedChannel(new ServerLogging()) {
      @Override
      protected SocketAddress remoteAddress0() {
        return new InetSocketAddress(address, 5555);
      }
    };
  }

  @Test
  void rejectsUnknownApi() {
    channel.writeInbound(TestHttp.request(HttpMethod.GET, "/unknown/users"));

    final FullHttpResponse response = channel.readOutbound();
    assertEquals(HttpResponseStatus.BAD_REQUEST, response.status());
    assertNull(channel.readInbound());
  }
}
