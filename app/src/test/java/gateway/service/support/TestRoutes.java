package gateway.service.support;

import static org.mockito.Mockito.mockStatic;

import gateway.service.utils.Constants;
import gateway.service.utils.Routes;
import io.github.bibekaryal86.shdsvc.AppEnvProperty;
import io.github.bibekaryal86.shdsvc.Secrets;
import io.github.bibekaryal86.shdsvc.dtos.EnvDetailsResponse.EnvDetails;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.mockito.MockedStatic;

/** Loads {@link Routes} with known values, without calling the env service. */
public final class TestRoutes {
  public static final String API = "someapi";
  public static final String API_USR = "api-user";
  public static final String API_PWD = "api-password";

  private TestRoutes() {}

  public static void load(final String targetBaseUrl) {
    initWith(envDetails(targetBaseUrl));
  }

  public static void initWith(final List<EnvDetails> envDetails) {
    try (MockedStatic<AppEnvProperty> env = mockStatic(AppEnvProperty.class)) {
      env.when(() -> AppEnvProperty.getEnvDetailsList(Constants.THIS_APP_NAME, true))
          .thenReturn(envDetails);
      Routes.init();
    }
  }

  public static List<EnvDetails> envDetails(final String targetBaseUrl) {
    return new ArrayList<>(
        List.of(
            listDetail(Constants.AUTH_EXCLUSIONS_NAME, List.of("/public", "/api/v1/tests/ping")),
            listDetail(Constants.BASIC_AUTH_NAME, List.of("/basicapi")),
            listDetail(
                Constants.PROXY_HEADERS,
                List.of("authorization", "content-type", "x-auth-token", "x-auth-header")),
            mapDetail("BASE_URLS_PRODUCTION", Map.of(API, "http://production.invalid")),
            mapDetail(
                "BASE_URLS_TESTING",
                Map.of(
                    API,
                    targetBaseUrl,
                    "basicapi",
                    targetBaseUrl,
                    "nocreds",
                    targetBaseUrl,
                    Constants.API_NAME_AUTH_SERVICE,
                    targetBaseUrl,
                    Constants.THIS_APP_NAME,
                    targetBaseUrl)),
            mapDetail(
                Constants.AUTH_APPS_NAME,
                Map.of(
                    API + "_usr",
                    encrypt(API_USR),
                    API + "_pwd",
                    encrypt(API_PWD),
                    Constants.THIS_APP_NAME + "_usr",
                    encrypt("gateway-user"),
                    Constants.THIS_APP_NAME + "_pwd",
                    encrypt("gateway-password")))));
  }

  private static EnvDetails listDetail(final String name, final List<String> value) {
    final EnvDetails details = new EnvDetails();
    details.setName(name);
    details.setListValue(value);
    return details;
  }

  private static EnvDetails mapDetail(final String name, final Map<String, String> value) {
    final EnvDetails details = new EnvDetails();
    details.setName(name);
    details.setMapValue(value);
    return details;
  }

  private static String encrypt(final String value) {
    try {
      return Secrets.encryptSecret(value);
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }
}
