package alphainterplanetary.teven.app.audit

import alphainterplanetary.teven.api.model.common.success
import alphainterplanetary.teven.app.requireAuthContext
import alphainterplanetary.teven.auth.withPermission
import alphainterplanetary.teven.core.security.Permission.VIEW_AUDIT_GLOBAL
import alphainterplanetary.teven.core.security.Permission.VIEW_AUDIT_ORGANIZATION
import alphainterplanetary.teven.service.audit.AuditService
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import org.koin.ktor.ext.inject

fun Route.auditRoutes() {
  val auditService by inject<AuditService>()

  route("/api/audit") {
    withPermission(VIEW_AUDIT_ORGANIZATION, VIEW_AUDIT_GLOBAL) {
      get {
        val authContext = requireAuthContext()
        val organizationId = call.request.queryParameters["organizationId"]?.toIntOrNull()
        val entityType = call.request.queryParameters["entityType"]?.trim()?.ifBlank { null }
        val entityId = call.request.queryParameters["entityId"]?.toIntOrNull()
        val action = call.request.queryParameters["action"]?.trim()?.ifBlank { null }
        val limit = call.request.queryParameters["limit"]?.toIntOrNull()
        val offset = call.request.queryParameters["offset"]?.toIntOrNull()

        val result = auditService.list(
          authContext = authContext,
          organizationId = organizationId,
          entityType = entityType,
          entityId = entityId,
          action = action,
          limit = limit,
          offset = offset,
        )
        call.respond(HttpStatusCode.OK, success(result))
      }
    }
  }
}
