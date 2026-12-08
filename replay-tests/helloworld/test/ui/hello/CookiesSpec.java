package ui.hello;

import static io.restassured.RestAssured.when;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.response.Response;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class CookiesSpec extends BaseSpec {

  @Test
  public void sameSiteAttribute() {
    Response response = when().get("/cookies");
    response.then().statusCode(200);

    assertThat(setCookieHeader(response, "strict-cookie"))
        .startsWith("strict-cookie=one")
        .contains("HTTPOnly")
        .containsIgnoringCase("SameSite=Strict");
    assertThat(setCookieHeader(response, "none-cookie"))
        .startsWith("none-cookie=two")
        .contains("Secure")
        .containsIgnoringCase("SameSite=None");
  }

  @Test
  public void sameSiteAttribute_isNotSentByDefault() {
    Response response = when().get("/cookies");

    assertThat(setCookieHeader(response, "plain-cookie"))
        .startsWith("plain-cookie=three")
        .doesNotContainIgnoringCase("SameSite");
  }

  @ParameterizedTest
  @ValueSource(strings = {"PLAY_SESSION", "PLAY_FLASH", "PLAY_ERRORS", "PLAY_LANG"})
  public void frameworkCookies_useSameSiteFromConfiguration(String cookieName) {
    Response response = when().get("/cookies");

    assertThat(setCookieHeader(response, cookieName)).containsIgnoringCase("SameSite=Lax");
  }

  private static String setCookieHeader(Response response, String cookieName) {
    List<String> headers = response.headers().getValues("Set-Cookie");
    return headers.stream()
        .filter(header -> header.startsWith(cookieName + "="))
        .findFirst()
        .orElseThrow(() -> new AssertionError("No cookie " + cookieName + " in " + headers));
  }
}
