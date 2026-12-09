package play.rebel;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import play.PlayBuilder;
import play.exceptions.TemplateNotFoundException;
import play.mvc.Http;
import play.mvc.Scope;

public class ViewTest {
  @BeforeEach
  public void setUp() {
    new PlayBuilder().build();
  }

  @Test
  public void missingTemplateForNonHtmlFormatRespondsBadRequestWithoutLeakingPath() {
    Http.Request request = request("txt");
    Http.Response response = response();

    new View("no/such/template.txt")
        .apply(request, response, new Scope.Session(), new Scope.RenderArgs(), new Scope.Flash());

    assertThat(response.status).isEqualTo(400);
    assertThat(body(response)).doesNotContain("template.txt");
  }

  @Test
  public void missingTemplateForHtmlFormatIsStillAnError() {
    Http.Request request = request("html");

    assertThatThrownBy(
            () ->
                new View("no/such/template.html")
                    .apply(
                        request,
                        response(),
                        new Scope.Session(),
                        new Scope.RenderArgs(),
                        new Scope.Flash()))
        .isInstanceOf(TemplateNotFoundException.class);
  }

  private Http.Request request(String format) {
    Http.Request request = new Http.Request();
    request.method = "GET";
    request.path = "/foo";
    request.format = format;
    Http.Request.setCurrent(request);
    return request;
  }

  private Http.Response response() {
    Http.Response response = new Http.Response();
    response.out = new ByteArrayOutputStream();
    return response;
  }

  private String body(Http.Response response) {
    return new String(((ByteArrayOutputStream) response.out).toByteArray(), UTF_8);
  }
}
