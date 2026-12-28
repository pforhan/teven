package alphainterplanetary.teven.app.organization

import alphainterplanetary.teven.api.model.common.failure
import alphainterplanetary.teven.api.model.common.success
import alphainterplanetary.teven.api.model.organization.CreateOrganizationRequest
import alphainterplanetary.teven.api.model.organization.UpdateOrganizationRequest
import alphainterplanetary.teven.app.requireAuthContext
import alphainterplanetary.teven.auth.withPermission
import alphainterplanetary.teven.core.security.Permission.MANAGE_ORGANIZATIONS_GLOBAL
import alphainterplanetary.teven.core.security.Permission.MANAGE_ORGANIZATION
import alphainterplanetary.teven.core.security.Permission.VIEW_ORGANIZATIONS_GLOBAL
import alphainterplanetary.teven.service.organization.OrganizationService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import org.koin.ktor.ext.inject

fun Route.organizationRoutes() {
  val organizationService by inject<OrganizationService>()

  route("/api/organizations") {
    withPermission(MANAGE_ORGANIZATIONS_GLOBAL) {
      post {
        val createOrganizationRequest = call.receive<CreateOrganizationRequest>()
        val authContext = requireAuthContext()
        val newOrganization =
          organizationService.createOrganization(authContext, createOrganizationRequest)
        call.respond(HttpStatusCode.Created, success(newOrganization))
      }

      delete("/{organization_id}") {
        val organizationId = call.parameters["organization_id"]?.toIntOrNull()
        if (organizationId == null) {
          call.respond(HttpStatusCode.BadRequest, failure("Invalid organization ID"))
          return@delete
        }
        val authContext = requireAuthContext()
        if (organizationService.deleteOrganization(organizationId, authContext)) {
          call.respond(HttpStatusCode.NoContent)
        } else {
          call.respond(HttpStatusCode.NotFound, failure("Organization not found"))
        }
      }

      post("/{organization_id}/restore") {
        val organizationId = call.parameters["organization_id"]?.toIntOrNull()
        if (organizationId == null) {
          call.respond(HttpStatusCode.BadRequest, failure("Invalid organization ID"))
          return@post
        }
        val authContext = requireAuthContext()
        val restored = organizationService.restoreOrganization(organizationId, authContext)
        if (restored != null) {
          call.respond(HttpStatusCode.OK, success(restored))
        } else {
          call.respond(HttpStatusCode.NotFound, failure("Organization not found"))
        }
      }
    }

    withPermission(MANAGE_ORGANIZATIONS_GLOBAL, MANAGE_ORGANIZATION) {
      put("/{organization_id}") {
        val organizationId = call.parameters["organization_id"]?.toIntOrNull()
        if (organizationId == null) {
          call.respond(HttpStatusCode.BadRequest, failure("Invalid organization ID"))
          return@put
        }
        val updateOrganizationRequest = call.receive<UpdateOrganizationRequest>()
        val authContext = requireAuthContext()
        val updatedOrganization = organizationService.updateOrganization(
          organizationId = organizationId,
          request = updateOrganizationRequest,
          authContext = authContext,
        )
        if (updatedOrganization != null) {
          call.respond(HttpStatusCode.OK, success(updatedOrganization))
        } else {
          call.respond(
            HttpStatusCode.NotFound,
            failure("Organization not found or no changes applied")
          )
        }
      }
    }

    withPermission(VIEW_ORGANIZATIONS_GLOBAL, MANAGE_ORGANIZATIONS_GLOBAL) {
      get {
        val search = call.request.queryParameters["search"]
        val limit = call.request.queryParameters["limit"]?.toIntOrNull()
        val offset = call.request.queryParameters["offset"]?.toLongOrNull()
        val sortBy = call.request.queryParameters["sortBy"]
        val sortOrder = call.request.queryParameters["sortOrder"]
        val status = call.request.queryParameters["status"]

        val organizations = organizationService.getOrganizations(
          search = search,
          limit = limit,
          offset = offset,
          sortBy = sortBy,
          sortOrder = sortOrder,
          status = status,
        )
        call.respond(HttpStatusCode.OK, success(organizations))
      }
    }

    withPermission(VIEW_ORGANIZATIONS_GLOBAL, MANAGE_ORGANIZATIONS_GLOBAL, MANAGE_ORGANIZATION) {
      get("/{organization_id}") {
        val organizationId = call.parameters["organization_id"]?.toIntOrNull()
        if (organizationId == null) {
          call.respond(HttpStatusCode.BadRequest, failure("Invalid organization ID"))
          return@get
        }
        val authContext = requireAuthContext()
        val organization = organizationService.getOrganizationById(organizationId, authContext.userId)
        if (organization != null) {
          call.respond(HttpStatusCode.OK, success(organization))
        } else {
          call.respond(HttpStatusCode.NotFound, failure("Organization not found"))
        }
      }
    }
  }
}