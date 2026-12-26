package gateway.service.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import gateway.service.dtos.GatewayRequestDetails;
import gateway.service.support.TestHttp;
import io.netty.handler.codec.http.HttpMethod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CommonTest {

  @Test
  void requestIdHandlesNullDetails() {
    final GatewayRequestDetails details =
        TestHttp.details(HttpMethod.GET, "/someapi", "someapi", "http://target");

    assertEquals(details.getRequestId(), Common.getRequestId(details));
    assertEquals("!NULL_GRD!", Common.getRequestId(null));
  }

  @ParameterizedTest
  @CsvSource({
    "/authsvc/api/v1/check-permissions, true",
    "/authsvc/api/v1/check-permissions/more, false",
    "/someapi/api/v1/check-permissions, false"
  })
  void checkPermissionsMustMatchWholeUri(final String uri, final boolean expected) {
    assertEquals(expected, Common.isCheckPermissions(TestHttp.request(HttpMethod.GET, uri)));
  }
}
