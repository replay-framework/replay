package play.mvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import play.ConfProperties;
import play.Play;

public class ContextPathTest {
  @AfterEach
  public void tearDown() {
    Play.configuration = new ConfProperties();
  }

  @Test
  public void noContextPathByDefault() {
    assertThat(ContextPath.parse(null)).isEqualTo("");
    assertThat(ContextPath.parse("")).isEqualTo("");
    assertThat(ContextPath.parse("  ")).isEqualTo("");
    assertThat(ContextPath.parse("/")).isEqualTo("");
    assertThat(ContextPath.fromConfiguration(new Properties())).isEqualTo("");
  }

  @Test
  public void contextPath() {
    assertThat(ContextPath.parse("/myapp")).isEqualTo("/myapp");
    assertThat(ContextPath.parse("/myapp/v2")).isEqualTo("/myapp/v2");
    assertThat(ContextPath.parse("/my-app_1.0~x")).isEqualTo("/my-app_1.0~x");
  }

  @Test
  public void removesTrailingSlashAndSpaces() {
    assertThat(ContextPath.parse("/myapp/")).isEqualTo("/myapp");
    assertThat(ContextPath.parse(" /myapp/v2// ")).isEqualTo("/myapp/v2");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "myapp",
        "/my app",
        "//myapp",
        "/my//app",
        "/myapp/..",
        "/./myapp",
        "/myapp/{id}",
        "/myapp.*",
        "/myapp?x=1",
        "http://localhost/myapp"
      })
  public void invalidContextPath(String value) {
    assertThatThrownBy(() -> ContextPath.parse(value))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(value);
  }

  @Test
  public void invalidSetting_failsWithMessageNamingTheSetting() {
    Properties configuration = new Properties();
    configuration.setProperty("http.path", "myapp");

    assertThatThrownBy(() -> ContextPath.fromConfiguration(configuration))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("http.path")
        .hasMessageContaining("myapp");
  }

  @Test
  public void current_followsTheConfiguration() {
    Play.configuration = new ConfProperties();
    assertThat(ContextPath.current()).isEqualTo("");

    Play.configuration.setProperty("http.path", "/first/");
    assertThat(ContextPath.current()).isEqualTo("/first");
    assertThat(ContextPath.current()).isEqualTo("/first");

    Play.configuration.setProperty("http.path", "/second");
    assertThat(ContextPath.current()).isEqualTo("/second");

    Play.configuration.setProperty("http.path", "/");
    assertThat(ContextPath.current()).isEqualTo("");

    Play.configuration.setProperty("http.path", "/third");
    Play.configuration.remove("http.path");
    assertThat(ContextPath.current()).isEqualTo("");
  }

  @Test
  public void current_failsForInvalidSetting() {
    Play.configuration = new ConfProperties();
    Play.configuration.setProperty("http.path", "myapp");

    assertThatThrownBy(ContextPath::current)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("http.path");

    Play.configuration.setProperty("http.path", "/myapp");
    assertThat(ContextPath.current()).isEqualTo("/myapp");
  }

  @Test
  public void cookiePath() {
    Play.configuration = new ConfProperties();
    assertThat(ContextPath.cookiePath()).isEqualTo("/");

    Play.configuration.setProperty("http.path", "/myapp/");
    assertThat(ContextPath.cookiePath()).isEqualTo("/myapp");

    Play.configuration.setProperty("http.path", "/");
    assertThat(ContextPath.cookiePath()).isEqualTo("/");
  }

  @Test
  public void prepend() {
    assertThat(ContextPath.prepend("", "/foo")).isEqualTo("/foo");
    assertThat(ContextPath.prepend("/myapp", "/foo")).isEqualTo("/myapp/foo");
    assertThat(ContextPath.prepend("/myapp", "/")).isEqualTo("/myapp/");
    assertThat(ContextPath.prepend("/myapp", "foo")).isEqualTo("/myapp/foo");
  }
}
