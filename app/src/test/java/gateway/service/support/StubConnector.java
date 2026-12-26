package gateway.service.support;

import io.github.bibekaryal86.shdsvc.Connector;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** Answers all calls made through {@link Connector}, on any thread, without network access. */
public final class StubConnector implements AutoCloseable {
  private final List<Request> requests = new CopyOnWriteArrayList<>();

  @SuppressWarnings("deprecation") // the only hook the library offers
  public StubConnector(final int status, final String body) {
    Connector.overrideClient(
        new OkHttpClient.Builder()
            .addInterceptor(chain -> {
              requests.add(chain.request());
              return new Response.Builder()
                  .request(chain.request())
                  .protocol(Protocol.HTTP_1_1)
                  .code(status)
                  .message("stub")
                  .body(ResponseBody.create(body, MediaType.get("application/json")))
                  .build();
            })
            .build());
  }

  public List<Request> requests() {
    return requests;
  }

  @Override
  @SuppressWarnings("deprecation")
  public void close() {
    Connector.overrideClient(new OkHttpClient());
  }
}
