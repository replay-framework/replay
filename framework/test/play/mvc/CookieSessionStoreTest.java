package play.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static play.mvc.Scope.Session.TS_KEY;

import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import play.Play;
import play.libs.Signer;

public class CookieSessionStoreTest {
  private final Http.Request request = new Http.Request();
  private final Http.Response response = new Http.Response();

  @BeforeEach
  public void setUp() {
    Play.configuration.setProperty(Scope.COOKIE_EXPIRATION_SETTING, "15mn");
  }

  @AfterEach
  public void tearDown() {
    Play.configuration.remove(ContextPath.SETTING);
  }

  @Test
  public void sessionCookie_isAvailableInWholeApplicationByDefault() {
    new CookieSessionStore().save(sessionWithUser(), request, response);

    assertThat(response.cookies.get(Scope.COOKIE_PREFIX + "_SESSION").path).isEqualTo("/");
  }

  @Test
  public void sessionCookie_isRestrictedToContextPath() {
    Play.configuration.setProperty(ContextPath.SETTING, "/myapp/v2");

    new CookieSessionStore().save(sessionWithUser(), request, response);

    assertThat(response.cookies.get(Scope.COOKIE_PREFIX + "_SESSION").path).isEqualTo("/myapp/v2");
  }

  @Test
  public void deletedSessionCookie_hasTheSamePathAsTheSessionCookie() {
    Play.configuration.setProperty(ContextPath.SETTING, "/myapp/v2");
    CookieSessionStore store = new CookieSessionStore();
    store.save(sessionWithUser(), request, response);
    request.cookies = response.cookies;
    Http.Response nextResponse = new Http.Response();

    Scope.Session session = store.restore(request);
    session.clear();
    store.save(session, request, nextResponse);

    Http.Cookie deleted = nextResponse.cookies.get(Scope.COOKIE_PREFIX + "_SESSION");
    assertThat(deleted.path).isEqualTo("/myapp/v2");
    assertThat(deleted.maxAge).isEqualTo(0);
  }

  @Test
  public void sessionCookieIssuedWithoutContextPath_isNotAcceptedUnderContextPath()
      throws Throwable {
    // The browsers send the cookies with Path=/ to the application under the context path as well,
    // but the logout deletes only the cookie of the context path: if the old cookie was accepted,
    // it would log the user in again after the logout.
    withStartedPlay(
        () -> {
          Http.Request requestWithOldCookie = requestWithSessionCookieOf("Bob");
          assertThat(new CookieSessionStore().restore(requestWithOldCookie).get("username"))
              .isEqualTo("Bob");

          Play.configuration.setProperty(ContextPath.SETTING, "/myapp/v2");

          assertThat(new CookieSessionStore().restore(requestWithOldCookie).get("username"))
              .isNull();
        });
  }

  @Test
  public void sessionCookie_isAcceptedOnlyUnderTheContextPathItWasIssuedFor() throws Throwable {
    withStartedPlay(
        () -> {
          Play.configuration.setProperty(ContextPath.SETTING, "/myapp");
          Http.Request requestWithCookieOfParentPath = requestWithSessionCookieOf("Bob");
          CookieSessionStore store = new CookieSessionStore();
          assertThat(store.restore(requestWithCookieOfParentPath).get("username"))
              .isEqualTo("Bob");

          // the browsers send the cookie of "/myapp" to "/myapp/v2" as well
          Play.configuration.setProperty(ContextPath.SETTING, "/myapp/v2");
          assertThat(store.restore(requestWithCookieOfParentPath).get("username")).isNull();
        });
  }

  @Test
  public void sessionCookieWithoutContextPath_staysValidAfterUpgrade() throws Throwable {
    // The signature has not changed for the applications without "http.path"
    withStartedPlay(
        () -> {
          Play.secretKey = "0112358";
          String expiresAt = String.valueOf(System.currentTimeMillis() + 60_000);
          String data = CookieDataCodec.encode(Map.of("username", "Bob", TS_KEY, expiresAt));
          String cookieName = Scope.COOKIE_PREFIX + "_SESSION";
          String cookieValue = new Signer("session-").sign(data) + "-" + data;
          Http.Request requestWithOldCookie = new Http.Request();
          requestWithOldCookie.cookies =
              Map.of(cookieName, new Http.Cookie(cookieName, cookieValue));

          assertThat(new CookieSessionStore().restore(requestWithOldCookie).get("username"))
              .isEqualTo("Bob");
        });
  }

  @Test
  public void salt_isDifferentForDifferentContextPaths() {
    assertThat(CookieSessionStore.salt("")).isEqualTo("session-");
    assertThat(CookieSessionStore.salt("/app")).isNotEqualTo(CookieSessionStore.salt("/app2"));
    // a context path + the beginning of the session data must not look like another context path
    assertThat(CookieSessionStore.salt("/app") + "2x=1")
        .isNotEqualTo(CookieSessionStore.salt("/app2") + "x=1");
  }

  /** @return a request with the session cookie, just as the application issues it right now */
  private static Http.Request requestWithSessionCookieOf(String username) {
    CookieSessionStore store = new CookieSessionStore();
    Play.secretKey = "0112358";
    Scope.Session session = store.restore(new Http.Request()); // the real session has a timestamp
    session.put("username", username);
    Http.Response issued = new Http.Response();
    store.save(session, new Http.Request(), issued);

    Http.Request request = new Http.Request();
    request.cookies = issued.cookies;
    return request;
  }

  private static void withStartedPlay(Executable test) throws Throwable {
    boolean wasStarted = Play.started;
    String secretKey = Play.secretKey;
    Play.started = true;
    try {
      test.execute();
    } finally {
      Play.started = wasStarted;
      Play.secretKey = secretKey;
    }
  }

  private static Scope.Session sessionWithUser() {
    Play.secretKey = "0112358";
    Scope.Session session = new Scope.Session();
    session.put("username", "Bob");
    return session;
  }

  @Test
  public void testSendOnlyIfChanged() {
    CookieSessionStore cookieSessionStore = new CookieSessionStore();
    // Mock secret
    Play.secretKey = "0112358";

    // Change nothing in the session
    Scope.Session session = cookieSessionStore.restore(request);
    cookieSessionStore.save(session, request, response);
    assertThat(response.cookies.get(Scope.COOKIE_PREFIX + "_SESSION")).isNull();

    // Change the session
    session = cookieSessionStore.restore(request);
    session.put("username", "Bob");
    cookieSessionStore.save(session, request, response);

    Http.Cookie sessionCookie = response.cookies.get(Scope.COOKIE_PREFIX + "_SESSION");
    assertThat(sessionCookie).isNotNull();
    assertThat(sessionCookie.value.contains("username")).isTrue();
    assertThat(sessionCookie.value.contains("Bob")).isTrue();
  }

  @Test
  public void testCanRestoreSessionAfterClearingItWithoutLosingData() {
    CookieSessionStore cookieSessionStore = new CookieSessionStore();
    Play.secretKey = "0112358";
    Play.started = true;

    Scope.Session sessionFromFirstRequest = cookieSessionStore.restore(request);

    sessionFromFirstRequest.clear();
    sessionFromFirstRequest.put("param", "value");
    cookieSessionStore.save(sessionFromFirstRequest, request, response);
    request.cookies = response.cookies;

    Scope.Session sessionFromSecondRequest = cookieSessionStore.restore(request);

    assertThat(sessionFromSecondRequest.data.size()).isEqualTo(2);
    assertThat(sessionFromSecondRequest.data.get("param")).isEqualTo("value");
    assertThat(sessionFromSecondRequest.data.containsKey(TS_KEY)).isTrue();
  }
}
