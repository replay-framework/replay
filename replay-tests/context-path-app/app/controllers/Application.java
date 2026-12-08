package controllers;

import static java.util.Collections.emptyMap;
import static java.util.Objects.requireNonNullElse;

import java.util.Map;
import play.mvc.Controller;
import play.mvc.Router;
import play.mvc.results.Redirect;
import play.rebel.View;

public class Application extends Controller {
  public View index() {
    return new View(
        "index.html",
        Map.of(
            "user", requireNonNullElse(session.get("user"), "nobody"),
            "message", requireNonNullElse(flash.get("message"), "")));
  }

  public Redirect login() {
    session.put("user", "alice");
    flash.put("message", "Welcome, alice!");
    return redirectToHome();
  }

  public Redirect logout() {
    session.clear();
    return redirectToHome();
  }

  /**
   * The URLs should be created by the router: it knows the context path. A hardcoded URL like
   * {@code new Redirect("/")} would lead out of the application.
   */
  private Redirect redirectToHome() {
    return new Redirect(Router.reverse("Application.index", emptyMap(), request, response).url);
  }
}
