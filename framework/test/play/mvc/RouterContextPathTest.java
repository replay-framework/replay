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
  public void contextPathIsCaseSensitive() {
    assertThat(Router.instance.matchRoute("POST", "/MYAPP/V2/auth/login")).isNull();
    assertThat(Router.instance.matchRoute("POST", "/MyApp/v2/auth/login")).isNull();
    assertThat(Router.instance.matchRoute("POST", "/myapp/V2/auth/login")).isNull();
    assertThat(Router.instance.matchRoute("GET", "/MYAPP/v2/")).isNull();
    assertThat(Router.instance.matchRoute("GET", "/MYAPP/v2")).isNull();
    assertThat(Router.instance.matchRoute("GET", "/MYAPP/v2/cards/123/requisites")).isNull();
    assertThatThrownBy(() -> Router.instance.route(request("/MYAPP/v2/")))
        .isInstanceOf(NotFound.class);
  }

  @Test
  public void restOfThePathIsMatchedAsBefore() {
    // the routes without parameters have always been case-insensitive: only the context path is not
    assertThat(action("POST", "/myapp/v2/AUTH/Login")).isEqualTo("AuthController.doLogin");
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
  public void contextPathIsMatchedLiterally() {
    Play.configuration.setProperty("http.path", "/v1.0");
    Router.clearForTests();
    Router.addRoute("GET", "/cards/{cardId}", "Cards.show");
    Router.addRoute("GET", "/public/", "staticDir:public");
    Router.addRoute("GET", "/robots.txt", "staticFile:/public/robots.txt");

    assertThat(action("GET", "/v1.0/cards/123")).isEqualTo("Cards.show");
    assertThatThrownBy(() -> Router.instance.routeOnlyStatic(request("/v1.0/public/a.js")))
        .isInstanceOf(RenderStatic.class);

    // the dot in the context path is not "any character"
    assertThat(Router.instance.matchRoute("GET", "/v1x0/cards/123")).isNull();
    assertThat(Router.instance.matchRoute("GET", "/v1.0x/cards/123")).isNull();
    Router.instance.routeOnlyStatic(request("/v1x0/public/a.js"));
    Router.instance.routeOnlyStatic(request("/v1x0/robots.txt"));
  }

  @Test
  public void contextPathIsAppliedToEveryAlternativeOfRoutePattern() {
    Router.addRoute("GET", "/news+|/articles+", "News.index");

    assertThat(action("GET", "/myapp/v2/news")).isEqualTo("News.index");
    assertThat(action("GET", "/myapp/v2/articles")).isEqualTo("News.index");
    assertThat(Router.instance.matchRoute("GET", "/news")).isNull();
    assertThat(Router.instance.matchRoute("GET", "/articles")).isNull();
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
