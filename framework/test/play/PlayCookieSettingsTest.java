package play;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

public class PlayCookieSettingsTest {
  private final ConfProperties configuration = new ConfProperties();

  @Test
  public void sameSiteIsOptional() {
    assertThatCode(() -> Play.validateCookieSettings(configuration)).doesNotThrowAnyException();
  }

  @Test
  public void validSameSite() {
    configuration.setProperty("application.session.cookie.sameSite", "strict");

    assertThatCode(() -> Play.validateCookieSettings(configuration)).doesNotThrowAnyException();
  }

  @Test
  public void invalidSameSite_failsWithMessageNamingTheSetting() {
    configuration.setProperty("application.session.cookie.sameSite", "relaxed");

    assertThatThrownBy(() -> Play.validateCookieSettings(configuration))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("application.session.cookie.sameSite")
        .hasMessageContaining("relaxed");
  }

  @Test
  public void sameSiteNoneWithoutSecure_isOnlyAWarning() {
    configuration.setProperty("application.session.cookie.sameSite", "none");

    assertThatCode(() -> Play.validateCookieSettings(configuration)).doesNotThrowAnyException();
  }
}
