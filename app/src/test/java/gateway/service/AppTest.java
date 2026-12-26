package gateway.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

import gateway.service.proxy.NettyServer;
import gateway.service.utils.Constants;
import gateway.service.utils.Routes;
import io.github.bibekaryal86.shdsvc.helpers.CommonUtilities;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

class AppTest {
  static final java.util.List<String> REQUIRED_KEYS =
      Constants.ENV_KEY_NAMES.stream().filter(key -> !Constants.ENV_PORT.equals(key)).toList();

  @Test
  void startsServerWhenOnlyThePortIsMissing() throws Exception {
    try (MockedStatic<CommonUtilities> env = mockEnvWithout(Constants.ENV_PORT);
        MockedStatic<Routes> routes = mockStatic(Routes.class);
        MockedConstruction<NettyServer> servers = mockConstruction(NettyServer.class)) {
      App.main(new String[0]);

      routes.verify(Routes::refreshRoutes);
      verify(servers.constructed().getFirst()).start();
    }
  }

  @ParameterizedTest
  @FieldSource("REQUIRED_KEYS")
  void refusesToStartWhenRequiredKeyIsMissing(final String missingKey) {
    try (MockedStatic<CommonUtilities> env = mockEnvWithout(missingKey);
        MockedStatic<Routes> routes = mockStatic(Routes.class);
        MockedConstruction<NettyServer> servers = mockConstruction(NettyServer.class)) {
      assertThrows(IllegalStateException.class, () -> App.main(new String[0]));

      routes.verifyNoInteractions();
    }
  }

  private static MockedStatic<CommonUtilities> mockEnvWithout(final String missingKey) {
    final Map<String, String> values = new HashMap<>();
    Constants.ENV_KEY_NAMES.forEach(key -> values.put(key, "value"));
    values.remove(missingKey);
    final MockedStatic<CommonUtilities> env = mockStatic(CommonUtilities.class);
    env.when(() -> CommonUtilities.getSystemEnvProperties(any())).thenReturn(values);
    return env;
  }
}
