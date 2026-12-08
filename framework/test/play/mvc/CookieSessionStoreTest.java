package play.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static play.mvc.Scope.Session.TS_KEY;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import play.Play;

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
  public void sessionCookieIssuedBeforeContextPathWasEnabled_isStillAccepted() {
    // Browsers send the cookies with Path=/ to every path, including the context path. The
    // signature doesn't depend on the cookie path, so the application cannot tell them apart.
    // That's why README recommends to change the secret when enabling "http.path" (see there).
    boolean wasStarted = Play.started;
    String secretKey = Play.secretKey;
    Play.started = true;
    try {
      CookieSessionStore store = new CookieSessionStore();
      Play.secretKey = "0112358";
      Scope.Session session = store.restore(request); // the real session has a timestamp
      session.put("username", "Bob");
      store.save(session, request, response);
      assertThat(response.cookies.get(Scope.COOKIE_PREFIX + "_SESSION").path).isEqualTo("/");

      Play.configuration.setProperty(ContextPath.SETTING, "/myapp/v2");
      Http.Request requestUnderContextPath = new Http.Request();
      requestUnderContextPath.cookies = response.cookies;

      assertThat(store.restore(requestUnderContextPath).get("username")).isEqualTo("Bob");

      Play.secretKey = "another-secret";
      assertThat(store.restore(requestUnderContextPath).get("username")).isNull();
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
