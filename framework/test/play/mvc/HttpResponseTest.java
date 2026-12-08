package play.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import play.Play;

public class HttpResponseTest {
  @AfterEach
  public void tearDown() {
    Play.configuration.remove(ContextPath.SETTING);
  }

  @Test
  public void cookiePath_isRootByDefault() {
    Http.Response response = new Http.Response();
    response.setCookie("one", "1");
    response.setCookie("two", "2", "1d");

    assertThat(response.cookies.get("one").path).isEqualTo("/");
    assertThat(response.cookies.get("two").path).isEqualTo("/");
    assertThat(new Http.Cookie("three", "3").path).isEqualTo("/");
  }

  @Test
  public void cookiePath_isContextPathByDefault() {
    Play.configuration.setProperty(ContextPath.SETTING, "/myapp/v2");
    Http.Response response = new Http.Response();

    response.setCookie("one", "1");
    response.setCookie("two", "2", "1d");
    response.removeCookie("three");

    assertThat(response.cookies.get("one").path).isEqualTo("/myapp/v2");
    assertThat(response.cookies.get("two").path).isEqualTo("/myapp/v2");
    assertThat(response.cookies.get("three").path).isEqualTo("/myapp/v2");
    assertThat(new Http.Cookie("four", "4").path).isEqualTo("/myapp/v2");
  }

  @Test
  public void cookiePath_canBeSetExplicitly() {
    Play.configuration.setProperty(ContextPath.SETTING, "/myapp/v2");
    Http.Response response = new Http.Response();

    response.setCookie("one", "1", null, "/", null, false);

    assertThat(response.cookies.get("one").path).isEqualTo("/");
  }

  @Test
  public void cookieDomain() {
    Http.Response response = new Http.Response();
    response.setCookie("testCookie", "testValue", "example.com", "/", 365, true, true);

    assertThat(response.cookies.get("testCookie").domain).isEqualTo("example.com");
    assertThat(response.cookies.get("testCookie").value).isEqualTo("testValue");
    assertThat(response.cookies.get("testCookie").maxAge).isEqualTo(365);
    assertThat(response.cookies.get("testCookie").path).isEqualTo("/");
    assertThat(response.cookies.get("testCookie").secure).isTrue();
    assertThat(response.cookies.get("testCookie").httpOnly).isTrue();
  }

  @Test
  public void cookieDomain_isOptional() {
    Http.Response response = new Http.Response();
    response.setCookie("testCookie", "testValue");
    assertThat(response.cookies.get("testCookie").domain).isNull();
  }

  @Test
  public void cookieSameSite_isNotSetByDefault() {
    Http.Response response = new Http.Response();
    response.setCookie("testCookie", "testValue");
    response.setCookie("testCookie2", "testValue", "example.com", "/", 365, true, true);

    assertThat(response.cookies.get("testCookie").sameSite).isNull();
    assertThat(response.cookies.get("testCookie2").sameSite).isNull();
  }

  @Test
  public void cookieSameSite() {
    Http.Response response = new Http.Response();
    response.setCookie(
        "testCookie", "testValue", null, "/", null, true, true, Http.SameSite.STRICT);

    assertThat(response.cookies.get("testCookie").sameSite).isEqualTo(Http.SameSite.STRICT);
  }

  @Test
  public void settingCookieAgain_overridesAllAttributes() {
    Http.Response response = new Http.Response();
    response.setCookie("testCookie", "one", null, "/", null, false, false, null);
    response.setCookie("testCookie", "two", null, "/", 60, true, true, Http.SameSite.NONE);

    Http.Cookie cookie = response.cookies.get("testCookie");
    assertThat(cookie.value).isEqualTo("two");
    assertThat(cookie.maxAge).isEqualTo(60);
    assertThat(cookie.secure).isTrue();
    assertThat(cookie.httpOnly).isTrue();
    assertThat(cookie.sameSite).isEqualTo(Http.SameSite.NONE);
  }

  @Test
  public void settingCookieAgain_withAnotherDomain_replacesTheCookie() {
    Http.Response response = new Http.Response();
    response.setCookie("testCookie", "one");
    response.setCookie("testCookie", "two", "example.com", "/", null, false);

    assertThat(response.cookies.get("testCookie").value).isEqualTo("two");
    assertThat(response.cookies.get("testCookie").domain).isEqualTo("example.com");
  }

  @Test
  public void parseSameSite() {
    assertThat(Http.SameSite.parse("lax")).isEqualTo(Http.SameSite.LAX);
    assertThat(Http.SameSite.parse("Strict")).isEqualTo(Http.SameSite.STRICT);
    assertThat(Http.SameSite.parse(" NONE ")).isEqualTo(Http.SameSite.NONE);
    assertThat(Http.SameSite.parse(null)).isNull();
    assertThat(Http.SameSite.parse(" ")).isNull();
    assertThatThrownBy(() -> Http.SameSite.parse("relaxed"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("relaxed");
  }

  @Test
  public void sameSiteFromConfiguration() {
    Properties configuration = new Properties();
    assertThat(Http.SameSite.fromConfiguration(configuration)).isNull();

    configuration.setProperty("application.session.cookie.sameSite", "strict");
    assertThat(Http.SameSite.fromConfiguration(configuration)).isEqualTo(Http.SameSite.STRICT);
  }

  @Test
  public void sameSiteFromConfiguration_invalidValue() {
    Properties configuration = new Properties();
    configuration.setProperty("application.session.cookie.sameSite", "relaxed");

    assertThatThrownBy(() -> Http.SameSite.fromConfiguration(configuration))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("application.session.cookie.sameSite")
        .hasMessageContaining("relaxed");
  }
}
