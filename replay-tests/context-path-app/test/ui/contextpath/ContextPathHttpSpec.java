package ui.contextpath;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import play.libs.Signer;
import play.mvc.CookieDataCodec;

public class ContextPathHttpSpec extends BaseSpec {
  @ParameterizedTest
  @ValueSource(strings = {"/myapp/v2/", "/myapp/v2"})
  void applicationIsServedUnderContextPath(String path) {
    HttpResponse<String> response = get(path);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("Hello from a context path");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/",
        "/login",
        "/files/hello.txt",
        "/public/classpath.txt",
        "/@status",
        "/myapp",
        "/myapp/login",
        "/myapp/v2x",
        "/myapp/v2x/",
        "/v2/myapp/",
        // the context path is case-sensitive
        "/MYAPP/v2/",
        "/myapp/V2/",
        "/MyApp/v2/login",
        "/MYAPP/v2/files/hello.txt",
        "/MYAPP/v2/@status",
      })
  void nothingIsServedOutsideOfContextPath(String path) {
    assertThat(get(path).statusCode()).isEqualTo(404);
  }

  @Test
  void linksIncludeContextPath() {
    String html = get("/myapp/v2/").body();

    assertThat(html)
        .contains("id=\"home\" href=\"/myapp/v2/\"")
        .contains("id=\"login\" href=\"/myapp/v2/login\"")
        .contains("id=\"logout\" href=\"/myapp/v2/logout\"")
        .contains("id=\"static-file\" href=\"/myapp/v2/files/hello.txt\"")
        .contains("id=\"classpath-file\" href=\"/myapp/v2/public/classpath.txt\"");
  }

  @Test
  void staticFilesAreServedUnderContextPath() {
    HttpResponse<String> file = get("/myapp/v2/files/hello.txt");
    assertThat(file.statusCode()).isEqualTo(200);
    assertThat(file.body()).isEqualTo("Hello from a static file");
  }

  @Test
  void classpathResourcesAreServedUnderContextPath() {
    // The file is extracted from classpath when a page refers to it
    get("/myapp/v2/");

    HttpResponse<String> file = get("/myapp/v2/public/classpath.txt");
    assertThat(file.statusCode()).isEqualTo(200);
    assertThat(file.body()).isEqualTo("Hello from a classpath resource");
  }

  @Test
  void statusPageIsServedUnderContextPath() {
    // Not 404. It's 401 because the status key is not configured
    assertThat(get("/myapp/v2/@status").statusCode()).isEqualTo(401);
  }

  @Test
  void redirectLeadsToContextPath() {
    HttpResponse<String> response = get("/myapp/v2/login");

    assertThat(response.statusCode()).isEqualTo(302);
    assertThat(response.headers().firstValue("Location").orElseThrow())
        .isEqualTo(serverUrl + "/myapp/v2/");
  }

  @Test
  void cookiesAreRestrictedToContextPath() {
    HttpResponse<String> response = get("/myapp/v2/login");

    assertThat(setCookie(response, "PLAY_SESSION")).containsIgnoringCase("Path=/myapp/v2");
    assertThat(setCookie(response, "PLAY_FLASH")).containsIgnoringCase("Path=/myapp/v2");
  }

  @Test
  void cookiesAreDeletedWithTheSamePath() {
    HttpResponse<String> login = get("/myapp/v2/login");
    String sessionCookie = setCookie(login, "PLAY_SESSION");
    String nameAndValue = sessionCookie.substring(0, sessionCookie.indexOf(';'));

    HttpResponse<String> logout = get("/myapp/v2/logout", "Cookie", nameAndValue);

    String deletedCookie = setCookie(logout, "PLAY_SESSION");
    assertThat(deletedCookie).containsIgnoringCase("Path=/myapp/v2");
    assertThat(deletedCookie).doesNotContain(nameAndValue);
  }

  @Test
  void sessionStartedUnderContextPathIsAccepted() {
    HttpResponse<String> login = get("/myapp/v2/login");
    String sessionCookie = setCookie(login, "PLAY_SESSION");
    String nameAndValue = sessionCookie.substring(0, sessionCookie.indexOf(';'));

    assertThat(get("/myapp/v2/", "Cookie", nameAndValue).body()).contains(user("alice"));
  }

  /**
   * The browsers send the cookies with Path=/ to the application under the context path as well,
   * e.g. the session of a user who logged in before "http.path" was enabled. But the logout deletes
   * only the cookie of the context path: if the old session was accepted, it would log the user in
   * again after the logout.
   */
  @Test
  void sessionStartedWithoutContextPathIsNotAccepted() throws Exception {
    String expiresAt = String.valueOf(System.currentTimeMillis() + 60_000);
    String data = CookieDataCodec.encode(Map.of("user", "alice", "___TS", expiresAt));
    String oldCookie = "PLAY_SESSION=" + new Signer("session-").sign(data) + "-" + data;

    assertThat(get("/myapp/v2/", "Cookie", oldCookie).body()).contains(user("nobody"));
  }

  private static String user(String name) {
    return "<p id=\"user\">" + name + "</p>";
  }
}
