package gateway.service.proxy;

import gateway.service.dtos.GatewayRequestDetails;
import gateway.service.utils.Common;
import gateway.service.utils.Constants;
import gateway.service.utils.Gateway;
import gateway.service.utils.Routes;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.http.*;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ServerLogging extends ChannelDuplexHandler {
  private static final Logger logger = LoggerFactory.getLogger(ServerLogging.class);

  @Override
  public void channelRead(
      @NotNull final ChannelHandlerContext channelHandlerContext, @NotNull final Object object)
      throws Exception {
    if (object instanceof FullHttpRequest fullHttpRequest) {
      final GatewayRequestDetails gatewayRequestDetails =
          extractGatewayRequestDetails(channelHandlerContext, fullHttpRequest);

      if (gatewayRequestDetails == null) {
        Gateway.sendErrorResponse(
            channelHandlerContext,
            HttpResponseStatus.BAD_REQUEST,
            "Gateway Request Details NULL Error...");
        return;
      }

      final String requestContentLength =
          fullHttpRequest.headers().get(HttpHeaderNames.CONTENT_LENGTH, "0");
      logger.info(
          "[{}] Request IN: [{}], [{}]",
          gatewayRequestDetails.getRequestId(),
          gatewayRequestDetails,
          requestContentLength);

      // set gateway request details in channel handler context for later use
      channelHandlerContext
          .channel()
          .attr(Constants.GATEWAY_REQUEST_DETAILS_KEY)
          .set(gatewayRequestDetails);
    }
    super.channelRead(channelHandlerContext, object);
  }

  @Override
  public void write(
      final ChannelHandlerContext channelHandlerContext,
      final Object object,
      final ChannelPromise channelPromise)
      throws Exception {
    if (object instanceof FullHttpResponse fullHttpResponse) {
      final String responseContentLength =
          fullHttpResponse.headers().get(HttpHeaderNames.CONTENT_LENGTH, "0");
      final HttpResponseStatus responseStatus = fullHttpResponse.status();
      GatewayRequestDetails gatewayRequestDetails =
          channelHandlerContext.channel().attr(Constants.GATEWAY_REQUEST_DETAILS_KEY).get();
      logger.info(
          "[{}] Response OUT: [{}], [{}] in [{}s]",
          Common.getRequestId(gatewayRequestDetails),
          responseStatus,
          responseContentLength,
          String.format("%.2f", (System.nanoTime() - gatewayRequestDetails.getStartTime()) / 1e9d));
    }
    super.write(channelHandlerContext, object, channelPromise);
  }

  private GatewayRequestDetails extractGatewayRequestDetails(
      final ChannelHandlerContext channelHandlerContext, final FullHttpRequest fullHttpRequest) {
    final long startTime = System.nanoTime();
    final String requestUri = fullHttpRequest.uri();
    final HttpMethod requestMethod = fullHttpRequest.method();
    final String apiName = extractApiName(requestUri);
    final String clientId = extractClientId(channelHandlerContext, fullHttpRequest);
    final String targetBaseUrl = Routes.getTargetBaseUrl(apiName);
    if (targetBaseUrl == null) {
      return null;
    }
    return new GatewayRequestDetails(
        requestMethod, requestUri, apiName, clientId, targetBaseUrl, startTime);
  }

  // App Engine adds "CLIENT_IP, FORWARDING_RULE_IP" to the end of x-forwarded-for
  // anything before those two is sent by the client and can be forged, so it is not used
  private String extractClientId(
      final ChannelHandlerContext channelHandlerContext, final FullHttpRequest fullHttpRequest) {
    final List<String> forwardedFor =
        fullHttpRequest.headers().getAll(Constants.HEADER_X_FORWARDED_FOR).stream()
            .flatMap(value -> Arrays.stream(value.split(",")))
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .toList();
    if (!forwardedFor.isEmpty()) {
      return forwardedFor.get(Math.max(0, forwardedFor.size() - 2));
    }

    final SocketAddress remoteAddress = channelHandlerContext.channel().remoteAddress();
    if (remoteAddress instanceof InetSocketAddress inetSocketAddress
        && inetSocketAddress.getAddress() != null) {
      return inetSocketAddress.getAddress().getHostAddress();
    }
    return String.valueOf(remoteAddress);
  }

  private String extractApiName(String requestUri) {
    if ("/".equals(requestUri) || "".equals(requestUri)) {
      return Constants.THIS_APP_NAME;
    }
    if (requestUri.startsWith("/")) {
      requestUri = requestUri.substring(1);
    }
    if (requestUri.contains("?")) {
      requestUri = requestUri.split("\\?")[0];
    }
    if (requestUri.contains("/")) {
      return requestUri.split("/")[0];
    }
    return requestUri;
  }

  //  private String extractHost(final URL url) {
  //    return url.getHost();
  //  }
  //
  //  private int extractPort(final URL url) {
  //    int port = url.getPort();
  //    if (port == -1) {
  //      if (url.getProtocol().equals(Constants.HTTPS_PROTOCOL)) {
  //        port = Constants.HTTPS_DEFAULT_PORT;
  //      } else {
  //        port = Constants.HTTP_DEFAULT_PORT;
  //      }
  //    }
  //    return port;
  //  }
}
