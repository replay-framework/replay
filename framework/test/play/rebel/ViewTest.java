package play.rebel;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import play.Play;
import play.PlayBuilder;
import play.PlayPlugin;
import play.plugins.PluginCollection;
import play.templates.Template;
import play.exceptions.TemplateNotFoundException;
import play.mvc.Http;
import play.mvc.Scope;

public class ViewTest {
  private final List<File> originalTemplatesPath = Play.templatesPath;
  private final PluginCollection originalPlugins = Play.pluginCollection;

  @BeforeEach
  public void setUp() {
    new PlayBuilder().build();
  }

  @AfterEach
  public void tearDown() {
    Http.Request.removeCurrent();
    Play.templatesPath = originalTemplatesPath;
    Play.pluginCollection = originalPlugins;
  }

  @Test
  public void missingTemplateForNonHtmlFormatRespondsBadRequestWithoutLeakingPath() {
    Http.Request request = request("txt");
    Http.Response response = response();

    new View("no/such/template.txt")
        .apply(request, response, new Scope.Session(), new Scope.RenderArgs(), new Scope.Flash());

    assertThat(response.status).isEqualTo(400);
    assertThat(body(response)).isEqualTo("Unsupported combination of path and Accept header");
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

  @Test
  public void missingIncludeWhileRenderingIsStillAnError(@TempDir File templatesDir)
      throws IOException {
    Files.writeString(new File(templatesDir, "foo.txt").toPath(), "template with a bad include");
    Play.templatesPath = List.of(templatesDir);
    PlayPlugin templateEngine =
        new PlayPlugin() {
          @Override
          public Optional<Template> loadTemplate(File file) {
            return Optional.of(
                new Template(file.getName()) {
                  @Override
                  public void compile() {}

                  @Override
                  protected String internalRender(Map<String, Object> args) {
                    throw new TemplateNotFoundException("missing.txt");
                  }
                });
          }
        };
    Play.pluginCollection =
        new PluginCollection() {
          {
            addPlugin(templateEngine);
          }
        };
    Http.Request request = request("txt");
    Http.Response response = response();

    assertThatThrownBy(
            () ->
                new View("foo.txt")
                    .apply(
                        request,
                        response,
                        new Scope.Session(),
                        new Scope.RenderArgs(),
                        new Scope.Flash()))
        .isInstanceOf(TemplateNotFoundException.class)
        .hasMessageContaining("missing.txt");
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
