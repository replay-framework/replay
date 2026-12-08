package play.mvc;

import static java.util.Collections.emptyMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import play.ConfProperties;
import play.Play;
import play.mvc.Router.MatchingRoute;
import play.mvc.results.NotFound;
import play.mvc.results.RenderStatic;

public class RouterContextPathTest {
  @BeforeEach
  public void setUp() {
    Router.clearForTests();
    Play.configuration = new ConfProperties();
    Play.configuration.setProperty("http.path", "/myapp/v2");

    Router.addRoute("GET", "/", "Home.index");
    Router.addRoute("GET", "/cards/{cardId}/requisites", "cards.Requisites.showPopup");
    Router.addRoute("POST", "/auth/login", "AuthController.doLogin");
    Router.addRoute("GET", "/public/", "staticDir:public");
    Router.addRoute("GET", "/robots.txt", "staticFile:/public/robots.txt");
  }

  @AfterEach
  public void tearDown() {
    Router.clearForTests();
    Play.configuration = new ConfProperties();
  }

  @Test
  public void routesAreServedUnderContextPath() {
    assertThat(action("GET", "/myapp/v2/")).isEqualTo("Home.index");
    assertThat(action("POST", "/myapp/v2/auth/login")).isEqualTo("AuthController.doLogin");

    MatchingRoute route = Router.instance.matchRoute("GET", "/myapp/v2/cards/123/requisites");
    assertThat(route).isNotNull();
    assertThat(route.route().action).isEqualTo("cards.Requisites.showPopup");
    assertThat(route.args()).isEqualTo(Map.of("cardId", "123"));
  }

  @Test
  public void routesAreNotServedWithoutContextPath() {
    assertThat(Router.instance.matchRoute("GET", "/")).isNull();
    assertThat(Router.instance.matchRoute("POST", "/auth/login")).isNull();
    assertThat(Router.instance.matchRoute("GET", "/cards/123/requisites")).isNull();
    assertThat(Router.instance.matchRoute("GET", "/public/style.css")).isNull();
    assertThat(Router.instance.matchRoute("GET", "/myapp/auth/login")).isNull();
    assertThat(Router.instance.matchRoute("GET", "/myapp/v2x")).isNull();
  }

  @Test
  public void homePageIsAvailableWithoutTrailingSlash() {
    assertThat(action("GET", "/myapp/v2")).isEqualTo("Home.index");
  }

  @Test
  public void staticFilesAreServedUnderContextPath() {
    // this is how the servers find static files: see PlayHandler
    assertThatThrownBy(
            () -> Router.instance.routeOnlyStatic(request("/myapp/v2/public/css/style.css")))
        .isInstanceOfSatisfying(
            RenderStatic.class, e -> assertThat(e.file).isEqualTo("public/css/style.css"));
    assertThatThrownBy(() -> Router.instance.routeOnlyStatic(request("/myapp/v2/robots.txt")))
        .isInstanceOfSatisfying(
            RenderStatic.class, e -> assertThat(e.file).isEqualTo("/public/robots.txt"));
  }

  @Test
  public void routeOnlyStatic_underContextPath() {
    assertThatThrownBy(() -> Router.instance.routeOnlyStatic(request("/myapp/v2/public/a.js")))
        .isInstanceOf(RenderStatic.class);
    Router.instance.routeOnlyStatic(request("/myapp/v2"));
    Router.instance.routeOnlyStatic(request("/public/a.js"));
  }

  @Test
  public void unknownPath() {
    assertThatThrownBy(() -> Router.instance.route(request("/auth/login")))
        .isInstanceOf(NotFound.class);
  }

  @Test
  public void reverseRouting_includesContextPath() {
    assertThat(url("Home.index", emptyMap())).isEqualTo("/myapp/v2/");
    assertThat(url("AuthController.doLogin", emptyMap())).isEqualTo("/myapp/v2/auth/login");
    assertThat(url("cards.Requisites.showPopup", Map.of("cardId", "123", "tab", "main")))
        .isEqualTo("/myapp/v2/cards/123/requisites?tab=main");
  }

  @Test
  public void fullUrl_includesContextPath() {
    assertThat(Router.getFullUrl("AuthController.doLogin", "https://example.com"))
        .isEqualTo("https://example.com/myapp/v2/auth/login");
  }

  @Test
  public void withoutContextPath_routesAreServedFromRoot() {
    Router.clearForTests();
    Play.configuration.remove("http.path");
    Router.addRoute("GET", "/", "Home.index");

    assertThat(action("GET", "/")).isEqualTo("Home.index");
    assertThat(url("Home.index", emptyMap())).isEqualTo("/");
  }

  private static String action(String method, String path) {
    MatchingRoute route = Router.instance.matchRoute(method, path);
    assertThat(route).as(() -> method + " " + path).isNotNull();
    return route.route().action;
  }

  private static String url(String action, Map<String, Object> args) {
    return Router.instance.actionToUrl(action, args, "", null).url;
  }

  private static Http.Request request(String path) {
    return Http.Request.createRequest(
        null, "GET", path, "", null, null, null, null, false, 80, "localhost", null, null);
  }
}
