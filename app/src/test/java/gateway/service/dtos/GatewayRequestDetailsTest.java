package gateway.service.dtos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import io.netty.handler.codec.http.HttpMethod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GatewayRequestDetailsTest {

  @ParameterizedTest
  @CsvSource({
    "/someapi/api/v1/users, /api/v1/users",
    "/someapi/users?id=1&name=a, /users?id=1&name=a",
    "/someapi, ''",
    "/, /"
  })
  void removesApiNameFromUri(final String uri, final String expected) {
    assertEquals(expected, details(uri).getRequestUriLessApiName());
  }

  @Test
  void exposesConstructorValues() {
    final GatewayRequestDetails details = details("/someapi/users");

    assertEquals(HttpMethod.GET, details.getRequestMethod());
    assertEquals("/someapi/users", details.getRequestUri());
    assertEquals("someapi", details.getApiName());
    assertEquals("client", details.getClientId());
    assertEquals("http://target", details.getTargetBaseUrl());
    assertEquals(42L, details.getStartTime());
  }

  @Test
  void generatesUniqueRequestIds() {
    assertNotEquals(details("/someapi").getRequestId(), details("/someapi").getRequestId());
  }

  private static GatewayRequestDetails details(final String uri) {
    return new GatewayRequestDetails(
        HttpMethod.GET, uri, "someapi", "client", "http://target", 42L);
  }
}
