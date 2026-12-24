package ui.hello.kotlin

import com.codeborne.selenide.Condition
import com.codeborne.selenide.Selenide
import org.apache.commons.io.FileUtils.readFileToString
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class HelloWorldSpec : BaseSpec() {
  @Test
  fun openHelloWorldPage() {
    Selenide.open("/")
    Selenide.element("h1").shouldHave(Condition.text("Hello, world!"))
  }

  @Test
  fun openStaticFile() {
    val downloadedFile = Selenide.download("/public/hello_world.txt", 4000)
    assertThat(downloadedFile.name).isEqualTo("hello_world.txt")
    assertThat(readFileToString(downloadedFile, "UTF-8")).isEqualTo("Hello, WinRar!")
  }

  @Test
  fun bindsKotlinCollectionsOfNonFinalClasses() {
    Selenide.open("/people?people[0].name=Ann&people[1].name=Bob&ages[x].name=Eve")
    Selenide.element("body").shouldHave(Condition.text("Ann,Bob;x=Eve"))
  }

  @Test
  fun kotlinPluginHandlesRawInvocation() {
    Selenide.open("/ping")
    Selenide.element("body").shouldHave(Condition.exactText("pong"))
    Selenide.open("/")
    Selenide.element("h1").shouldHave(Condition.text("Hello, world!"))
  }
}