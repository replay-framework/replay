package controllers

import play.modules.pdf.PdfResult
import play.mvc.PlayController
import play.mvc.results.RenderText
import play.rebel.View

class HelloWorld : PlayController {
  fun hello(): View {
    return View("hello.html", mapOf("who" to "world"))
  }

  fun helloPdf(): PdfResult {
    return PdfResult("hello.html").with("who", "PDF World on Kotlin")
  }

  // Kotlin compiles List<Person> to List<? extends Person>
  fun people(people: List<Person>, ages: Map<String, Person>): RenderText {
    val names = people.joinToString(",") { it.name }
    val byAge = ages.toSortedMap().map { "${it.key}=${it.value.name}" }.joinToString(",")
    return RenderText("$names;$byAge")
  }
}

open class Person {
  var name: String = ""
}