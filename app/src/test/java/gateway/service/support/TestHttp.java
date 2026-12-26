package gateway.service.support;

import gateway.service.dtos.GatewayRequestDetails;
import gateway.service.utils.Constants;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpVersion;
import java.nio.charset.StandardCharsets;

public final class TestHttp {
  private TestHttp() {}

  public static FullHttpRequest request(final HttpMethod method, final String uri) {
    return request(method, uri, "");
  }

  public static FullHttpRequest request(
      final HttpMethod method, final String uri, final String body) {
    return new DefaultFullHttpRequest(
        HttpVersion.HTTP_1_1, method, uri, Unpooled.copiedBuffer(body, StandardCharsets.UTF_8));
  }

  public static GatewayRequestDetails details(
      final HttpMethod method, final String uri, final String apiName, final String baseUrl) {
    return new GatewayRequestDetails(method, uri, apiName, "127.0.0.1", baseUrl, System.nanoTime());
  }

  public static EmbeddedChannel channel(
      final GatewayRequestDetails details, final ChannelHandler... handlers) {
    final EmbeddedChannel channel = new EmbeddedChannel(handlers);
    channel.attr(Constants.GATEWAY_REQUEST_DETAILS_KEY).set(details);
    return channel;
  }

  public static String body(final FullHttpResponse response) {
    return response.content().toString(StandardCharsets.UTF_8);
  }

  /** Ignores close, so that several requests can go through one handler instance. */
  public static final class KeepOpen extends ChannelOutboundHandlerAdapter {
    @Override
    public void close(final ChannelHandlerContext ctx, final ChannelPromise promise) {
      promise.setSuccess();
    }
  }
}
