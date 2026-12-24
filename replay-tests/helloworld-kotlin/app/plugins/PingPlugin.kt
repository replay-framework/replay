package plugins

import play.PlayPlugin
import play.mvc.Http.Request
import play.mvc.Http.Response
import play.mvc.Scope.Flash
import play.mvc.Scope.RenderArgs
import play.mvc.Scope.Session

/**
 * Answers `/ping` from [rawInvocation], without the invoker thread pool. The server backends pass
 * null for the session, the render args and the flash: with non-null parameters, Kotlin would throw
 * on every request.
 */
class PingPlugin : PlayPlugin() {
  override fun rawInvocation(
    request: Request,
    response: Response,
    session: Session?,
    renderArgs: RenderArgs?,
    flash: Flash?
  ): Boolean {
    if (request.path != "/ping") return false

    response.contentType = "text/plain"
    response.print("pong")
    return true
  }
}
