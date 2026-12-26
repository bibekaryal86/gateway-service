package gateway.service.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import gateway.service.support.StubConnector;
import io.github.bibekaryal86.shdsvc.dtos.AuthToken;
import io.github.bibekaryal86.shdsvc.dtos.HttpResponse;
import okhttp3.Request;
import org.junit.jupiter.api.Test;

class ValidateTest {

  @Test
  void callsValidateUrlWithAppIdAndToken() {
    try (StubConnector connector = new StubConnector(200, "{\"isSuperUser\":true}")) {
      final HttpResponse<AuthToken> response = Validate.validateToken("Bearer abc", 7);

      final Request request = connector.requests().getFirst();
      assertEquals("GET", request.method());
      assertEquals("http://authsvc.invalid/validate/7", request.url().toString());
      assertEquals("Bearer abc", request.header("Authorization"));
      assertEquals(200, response.statusCode());
      assertTrue(response.responseBody().getIsSuperUser());
    }
  }

  @Test
  void returnsFailureStatus() {
    try (StubConnector connector = new StubConnector(401, "{}")) {
      assertEquals(401, Validate.validateToken("Bearer abc", 7).statusCode());
    }
  }
}
