package ui.contextpath;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.codeborne.selenide.Configuration;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import play.server.Starter;

public class BaseSpec {
  /** Must be the same as "http.path" in conf/application.conf */
  protected static final String CONTEXT_PATH = "/myapp/v2";

  private static final AtomicBoolean appStarted = new AtomicBoolean(false);
  private static final HttpClient http =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

  /** The address of the server, without the context path */
  protected static String serverUrl;

  @BeforeEach
  final void setUp() {
    System.setProperty("webdriver.http.factory", "jdk-http-client");
    startApp();
  }

  private static synchronized void startApp() {
    if (appStarted.get()) return;

    int port = Starter.start("test");

    serverUrl = "http://localhost:" + port;
    Configuration.baseUrl = serverUrl + CONTEXT_PATH;
    appStarted.set(true);
  }

  /**
   * @param path the full path, including the context path (if the test wants it)
   * @param headers pairs of header names and values
   */
  protected static HttpResponse<String> get(String path, String... headers) {
    try {
      HttpRequest.Builder request = HttpRequest.newBuilder().uri(URI.create(serverUrl + path));
      if (headers.length > 0) {
        request.headers(headers);
      }
      return http.send(request.build(), HttpResponse.BodyHandlers.ofString(UTF_8));
    } catch (IOException e) {
      throw new RuntimeException("Failed to get " + path, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new RuntimeException("Interrupted while getting " + path, e);
    }
  }

  /** @return the whole "Set-Cookie" header for the cookie with given name */
  protected static String setCookie(HttpResponse<?> response, String cookieName) {
    List<String> setCookies = response.headers().allValues("Set-Cookie");
    return setCookies.stream()
        .filter(header -> header.startsWith(cookieName + "="))
        .findFirst()
        .orElseThrow(
            () ->
                new AssertionError(
                    "Cookie " + cookieName + " not found in Set-Cookie headers: " + setCookies));
  }
}
