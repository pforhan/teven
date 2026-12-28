package alphainterplanetary.teven.app

import alphainterplanetary.teven.api.model.common.failure
import alphainterplanetary.teven.app.admin.adminRoutes
import alphainterplanetary.teven.app.invitation.invitationRoutes
import alphainterplanetary.teven.app.invitation.publicInvitationRoutes
import alphainterplanetary.teven.app.audit.auditRoutes
import alphainterplanetary.teven.app.customer.customerRoutes
import alphainterplanetary.teven.app.event.eventRoutes
import alphainterplanetary.teven.app.inventory.inventoryRoutes
import alphainterplanetary.teven.app.organization.organizationRoutes
import alphainterplanetary.teven.app.report.reportRoutes
import alphainterplanetary.teven.app.role.roleRoutes
import alphainterplanetary.teven.app.user.userRoutes
import alphainterplanetary.teven.core.security.AuthContext
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.http.content.default
import io.ktor.server.http.content.staticResources
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.respond
import io.ktor.server.routing.*

fun Application.configureRouting() {
  routing {
    authRoutes()
    publicInvitationRoutes()
    authenticate("auth-jwt") {
      intercept(ApplicationCallPipeline.Plugins) {
        val principal = call.principal<AuthContext>()
        if (principal?.organizationDisabled == true) {
          val method = call.request.httpMethod
          val path = call.request.path()
          val isRead =
            method == HttpMethod.Get || method == HttpMethod.Head || method == HttpMethod.Options
          val isRestore = method == HttpMethod.Post && path.endsWith("/restore")
          if (!isRead && !isRestore) {
            call.respond(
              HttpStatusCode.Forbidden,
              failure("Organization is deactivated; restore it before making changes."),
            )
            finish()
          }
        }
      }
      userRoutes()
      eventRoutes()
      customerRoutes()
      inventoryRoutes()
      reportRoutes()
      auditRoutes()
      roleRoutes()
      organizationRoutes()
      invitationRoutes()
      adminRoutes()
    }

    // Catch-all for unmatched API routes
    route("/api") {
      get("/{...}") {
        call.respond(HttpStatusCode.NotFound, failure("API endpoint not found"))
      }
      post("/{...}") {
        call.respond(HttpStatusCode.NotFound, failure("API endpoint not found"))
      }
      put("/{...}") {
        call.respond(HttpStatusCode.NotFound, failure("API endpoint not found"))
      }
      delete("/{...}") {
        call.respond(HttpStatusCode.NotFound, failure("API endpoint not found"))
      }
    }

    // Serve static content last, so API routes are matched first
    staticResources("/", "static") {
      default("index.html")
    }
  }
}

fun RoutingContext.maybeAuthContext(): AuthContext? = call.principal<AuthContext>()
fun RoutingContext.requireAuthContext(): AuthContext = maybeAuthContext()!!
