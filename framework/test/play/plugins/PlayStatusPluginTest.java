package play.plugins;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import play.ConfProperties;
import play.Play;
import play.mvc.Http;
import play.mvc.Http.Header;
import play.mvc.Scope;

public class PlayStatusPluginTest {
  private final PlayStatusPlugin plugin = new PlayStatusPlugin();
  private boolean wasStarted;

  @BeforeEach
  public void setUp() {
    Play.configuration = new ConfProperties();
    wasStarted = Play.started;
    Play.started = true;
  }

  @AfterEach
  public void tearDown() {
    Play.started = wasStarted;
    Play.configuration = new ConfProperties();
  }

  @Test
  public void statusIsNotAvailableWithoutKey() throws Exception {
    Http.Response text = invoke("/@status");
    assertThat(text.status).isEqualTo(401);
    assertThat(text.contentType).isEqualTo("text/plain");
    assertThat(body(text)).isEqualTo("Not authorized");

    Http.Response json = invoke("/@status.json");
    assertThat(json.status).isEqualTo(401);
    assertThat(json.contentType).isEqualTo("application/json");
    assertThat(body(json)).isEqualTo("{\"error\": \"Not authorized\"}");
  }

  @Test
  public void otherPathsAreNotHandled() throws Exception {
    assertThat(invoke("/")).isNull();
    assertThat(invoke("/@status/foo")).isNull();
    assertThat(invoke("/status")).isNull();
  }

  @Test
  public void statusIsAvailableUnderContextPath() throws Exception {
    Play.configuration.setProperty("http.path", "/myapp/v2");

    assertThat(invoke("/myapp/v2/@status").status).isEqualTo(401);
    assertThat(invoke("/myapp/v2/@status.json").status).isEqualTo(401);
    assertThat(invoke("/@status")).isNull();
    assertThat(invoke("/@status.json")).isNull();
  }

  @Test
  public void formatDoesNotDependOnContextPath() throws Exception {
    Play.configuration.setProperty("http.path", "/app.json");

    Http.Response text = invoke("/app.json/@status");
    assertThat(text.contentType).isEqualTo("text/plain");
    assertThat(body(text)).isEqualTo("Not authorized");

    Http.Response json = invoke("/app.json/@status.json");
    assertThat(json.contentType).isEqualTo("application/json");
    assertThat(body(json)).isEqualTo("{\"error\": \"Not authorized\"}");
  }

  @Test
  public void statusFormatForAuthorizedRequest() throws Exception {
    Play.configuration.setProperty("http.path", "/app.json");
    Play.configuration.setProperty("application.statusKey", "secret");

    Http.Response text = invoke("/app.json/@status", "secret");
    assertThat(text.status).isEqualTo(200);
    assertThat(text.contentType).isEqualTo("text/plain");
    assertThat(body(text)).doesNotStartWith("{");

    Http.Response json = invoke("/app.json/@status.json", "secret");
    assertThat(json.status).isEqualTo(200);
    assertThat(json.contentType).isEqualTo("application/json");
    assertThat(body(json)).startsWith("{");
  }

  /** @return the response, or null if the request was not handled by the plugin */
  private Http.Response invoke(String path) throws Exception {
    return invoke(path, null);
  }

  private Http.Response invoke(String path, String authorization) throws Exception {
    Http.Request request =
        Http.Request.createRequest(
            null, "GET", path, "", null, null, null, null, false, 80, "localhost", null, null);
    if (authorization != null) {
      request.headers.put("authorization", new Header("authorization", authorization));
    }
    Http.Response response = new Http.Response();
    response.out = new ByteArrayOutputStream();

    boolean handled =
        plugin.rawInvocation(
            request, response, new Scope.Session(), new Scope.RenderArgs(), new Scope.Flash());
    return handled ? response : null;
  }

  private static String body(Http.Response response) {
    return response.out.toString(UTF_8);
  }
}
