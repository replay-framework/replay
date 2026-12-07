package ui.hello;

import static io.restassured.RestAssured.given;
import static io.restassured.RestAssured.when;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Timeout.ThreadMode.SEPARATE_THREAD;

import controllers.Downloads;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import java.io.IOException;
import java.net.Socket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Actions returning {@link play.mvc.results.RenderBinary} (file, stream with/without length).
 *
 * <p>The timeout makes a test fail (instead of hanging forever) if the server promises a body
 * but never sends it.
 */
@Timeout(value = 10, threadMode = SEPARATE_THREAD)
public class DownloadSpec extends BaseSpec {
  private static final byte[] CONTENT = Downloads.content();

  @ParameterizedTest
  @ValueSource(strings = {"file", "stream-with-length", "stream-without-length"})
  public void downloadsEntireContent(String name) {
    Response response = when().get("/download/" + name);

    response
        .then()
        .statusCode(200)
        .header("Content-Type", startsWith("text/csv"))
        .header("Content-Disposition", equalTo("attachment; filename=\"" + name + ".csv\""));
    assertThat(response.asByteArray()).isEqualTo(CONTENT);
  }

  @ParameterizedTest
  @ValueSource(strings = {"file", "stream-with-length"})
  public void sendsContentLength_ifKnown(String name) {
    when()
        .get("/download/" + name)
        .then()
        .statusCode(200)
        .header("Content-Length", equalTo(String.valueOf(CONTENT.length)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"file", "stream-with-length", "stream-without-length"})
  public void headRequest_getsNoBody(String name) {
    Response response = when().head("/download/" + name);

    response.then().statusCode(200);
    assertThat(response.asByteArray()).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"file", "stream-with-length", "stream-without-length"})
  public void connectionStaysUsable_afterDownload(String name) {
    for (int i = 0; i < 3; i++) {
      assertThat(when().get("/download/" + name).asByteArray()).isEqualTo(CONTENT);
      when().get("/hello/again").then().statusCode(200);
    }
  }

  @Test
  public void streamsRequestBodyBackToClient() {
    Response response = given().body(CONTENT).contentType("text/csv").when().post("/download/echo");

    response.then().statusCode(200);
    assertThat(response.asByteArray()).isEqualTo(CONTENT);
  }

  @ParameterizedTest
  @ValueSource(strings = {"file", "stream-with-length", "stream-without-length"})
  public void downloadsEntireContent_andClosesConnection_forHttp10Client(String name)
      throws IOException {
    try (Socket socket = new Socket("localhost", RestAssured.port)) {
      socket.setSoTimeout(5000);
      String request = "GET /download/" + name + " HTTP/1.0\r\nHost: localhost\r\n\r\n";
      socket.getOutputStream().write(request.getBytes(ISO_8859_1));
      socket.getOutputStream().flush();

      // HTTP/1.0 doesn't know chunks: the body lasts until the server closes the connection
      String response = new String(socket.getInputStream().readAllBytes(), ISO_8859_1);

      assertThat(response).startsWith("HTTP/1.").contains(" 200 ");
      assertThat(response.substring(response.indexOf("\r\n\r\n") + 4))
          .isEqualTo(new String(CONTENT, ISO_8859_1));
    }
  }
}
