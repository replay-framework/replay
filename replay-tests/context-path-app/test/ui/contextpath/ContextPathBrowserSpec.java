package ui.contextpath;

import static com.codeborne.selenide.Condition.text;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.open;
import static com.codeborne.selenide.WebDriverConditions.url;
import static com.codeborne.selenide.WebDriverConditions.urlContaining;
import static com.codeborne.selenide.Selenide.webdriver;

import org.junit.jupiter.api.Test;

public class ContextPathBrowserSpec extends BaseSpec {
  @Test
  void userStaysInsideContextPathAndSessionCookieWorks() {
    open("/");
    $("#title").shouldHave(text("Hello from a context path"));
    $("#user").shouldHave(text("nobody"));

    $("#login").click();
    webdriver().shouldHave(url(serverUrl + "/myapp/v2/"));
    $("#user").shouldHave(text("alice"));
    $("#message").shouldHave(text("Welcome, alice!"));

    $("#logout").click();
    webdriver().shouldHave(url(serverUrl + "/myapp/v2/"));
    $("#user").shouldHave(text("nobody"));
  }

  @Test
  void linkToStaticFile() {
    open("/");

    $("#static-file").click();

    webdriver().shouldHave(urlContaining("/myapp/v2/files/hello.txt"));
    $("body").shouldHave(text("Hello from a static file"));
  }
}
