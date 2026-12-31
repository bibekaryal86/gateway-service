package gateway.service.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import gateway.service.support.TestRoutes;
import io.github.bibekaryal86.shdsvc.dtos.EnvDetailsResponse.EnvDetails;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RoutesTest {

  @Test
  void loadsBaseUrlsOfActiveProfile() {
    TestRoutes.load("http://target");

    assertEquals("http://target", Routes.getTargetBaseUrl(TestRoutes.API));
    assertEquals("http://target", Routes.getRoutesMap().get(TestRoutes.API));
    assertNull(Routes.getTargetBaseUrl("unknown"));
  }

  @Test
  void loadsListsAndDecryptsAuthApps() {
    TestRoutes.load("http://target");

    assertEquals(List.of("/public", "/api/v1/tests/ping"), Routes.getAuthExclusions());
    assertEquals(List.of("/basicapi"), Routes.getBasicAuthApis());
    assertEquals(
        List.of(Constants.API_NAME_AUTH_SERVICE, Constants.THIS_APP_NAME),
        Routes.getAuthAppsSkip());
    assertEquals(4, Routes.getProxyHeaders().size());
    assertEquals(TestRoutes.API_USR, Routes.getAuthApps().get("someapi_usr"));
    assertEquals(TestRoutes.API_PWD, Routes.getAuthApps().get("someapi_pwd"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        Constants.AUTH_EXCLUSIONS_NAME,
        Constants.BASIC_AUTH_NAME,
        Constants.PROXY_HEADERS,
        Constants.AUTH_APPS_NAME,
        Constants.AUTH_APPS_SKIP,
        "BASE_URLS_TESTING"
      })
  void failsWhenAnyEnvDetailIsMissing(final String missingName) {
    final List<EnvDetails> envDetails = TestRoutes.envDetails("http://target");
    envDetails.removeIf(envDetail -> envDetail.getName().equals(missingName));

    assertThrows(NoSuchElementException.class, () -> TestRoutes.initWith(envDetails));
  }
}
