package alphainterplanetary.teven.app.inventory

import alphainterplanetary.teven.api.model.common.failure
import alphainterplanetary.teven.api.model.common.success
import alphainterplanetary.teven.api.model.inventory.CreateInventoryItemRequest
import alphainterplanetary.teven.api.model.inventory.TrackInventoryUsageRequest
import alphainterplanetary.teven.api.model.inventory.UpdateInventoryItemRequest
import alphainterplanetary.teven.app.requireAuthContext
import alphainterplanetary.teven.auth.withPermission
import alphainterplanetary.teven.core.security.Permission.MANAGE_INVENTORY_GLOBAL
import alphainterplanetary.teven.core.security.Permission.MANAGE_INVENTORY_ORGANIZATION
import alphainterplanetary.teven.core.security.Permission.VIEW_INVENTORY_GLOBAL
import alphainterplanetary.teven.core.security.Permission.VIEW_INVENTORY_ORGANIZATION
import alphainterplanetary.teven.service.inventory.InventoryService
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

fun Route.inventoryRoutes() {
  val inventoryService by inject<InventoryService>()

  route("/api/inventory") {
    // Create Inventory Item
    withPermission(MANAGE_INVENTORY_ORGANIZATION, MANAGE_INVENTORY_GLOBAL) {
      post {
        val authContext = requireAuthContext()
        val createInventoryItemRequest = call.receive<CreateInventoryItemRequest>()
        val newInventoryItem = inventoryService.createInventoryItem(authContext, createInventoryItemRequest)
        call.respond(HttpStatusCode.Created, success(newInventoryItem))
      }
    }

    // Update Inventory Item
    withPermission(MANAGE_INVENTORY_ORGANIZATION, MANAGE_INVENTORY_GLOBAL) {
      put("{inventory_id}") {
        val authContext = requireAuthContext()
        val inventoryId = call.parameters["inventory_id"]?.toIntOrNull()
        if (inventoryId == null) {
          call.respond(HttpStatusCode.BadRequest, failure("Invalid inventory ID"))
          return@put
        }
        val updateInventoryItemRequest = call.receive<UpdateInventoryItemRequest>()
        val updatedInventoryItem = inventoryService.updateInventoryItem(
          authContext = authContext,
          inventoryId = inventoryId,
          updateInventoryItemRequest = updateInventoryItemRequest,
        )
        if (updatedInventoryItem != null) {
          call.respond(HttpStatusCode.OK, success(updatedInventoryItem))
        } else {
          call.respond(
            HttpStatusCode.NotFound,
            failure("Inventory item not found or no changes applied")
          )
        }
      }
    }

    // Deactivate Inventory Item (soft delete)
    withPermission(MANAGE_INVENTORY_ORGANIZATION, MANAGE_INVENTORY_GLOBAL) {
      delete("{inventory_id}") {
        val authContext = requireAuthContext()
        val inventoryId = call.parameters["inventory_id"]?.toIntOrNull()
        if (inventoryId == null) {
          call.respond(HttpStatusCode.BadRequest, failure("Invalid inventory ID"))
          return@delete
        }
        if (inventoryService.deleteInventoryItem(authContext, inventoryId)) {
          call.respond(HttpStatusCode.NoContent)
        } else {
          call.respond(HttpStatusCode.NotFound, failure("Inventory item not found"))
        }
      }

      post("{inventory_id}/restore") {
        val authContext = requireAuthContext()
        val inventoryId = call.parameters["inventory_id"]?.toIntOrNull()
        if (inventoryId == null) {
          call.respond(HttpStatusCode.BadRequest, failure("Invalid inventory ID"))
          return@post
        }
        val restored = inventoryService.restoreInventoryItem(authContext, inventoryId)
        if (restored != null) {
          call.respond(HttpStatusCode.OK, success(restored))
        } else {
          call.respond(HttpStatusCode.NotFound, failure("Inventory item not found"))
        }
      }
    }

    // View Inventory Items
    withPermission(VIEW_INVENTORY_ORGANIZATION, VIEW_INVENTORY_GLOBAL) {
      get {
        val authContext = requireAuthContext()
        val organizationId = call.request.queryParameters["organizationId"]?.toIntOrNull()
        val search = call.request.queryParameters["search"]
        val limit = call.request.queryParameters["limit"]?.toIntOrNull()
        val offset = call.request.queryParameters["offset"]?.toLongOrNull()
        val sortBy = call.request.queryParameters["sortBy"]
        val sortOrder = call.request.queryParameters["sortOrder"]
        val status = call.request.queryParameters["status"]

        val inventoryItems = inventoryService.getInventoryItems(
          authContext = authContext,
          organizationId = organizationId,
          search = search,
          limit = limit,
          offset = offset,
          sortBy = sortBy,
          sortOrder = sortOrder,
          status = status,
        )
        call.respond(HttpStatusCode.OK, success(inventoryItems))
      }

      get("{inventory_id}") {
        val authContext = requireAuthContext()
        val inventoryId = call.parameters["inventory_id"]?.toIntOrNull()
        if (inventoryId == null) {
          call.respond(HttpStatusCode.BadRequest, failure("Invalid inventory ID"))
          return@get
        }
        val inventoryItem = inventoryService.getInventoryItemById(authContext, inventoryId)
        if (inventoryItem != null) {
          call.respond(HttpStatusCode.OK, success(inventoryItem))
        } else {
          call.respond(HttpStatusCode.NotFound, failure("Inventory item not found"))
        }
      }
    }

    // Track Inventory Usage
    withPermission(MANAGE_INVENTORY_ORGANIZATION) {
      post("{inventory_id}/usage") {
        val authContext = requireAuthContext()
        val inventoryId = call.parameters["inventory_id"]?.toIntOrNull()
        if (inventoryId == null) {
          call.respond(HttpStatusCode.BadRequest, failure("Invalid inventory ID"))
          return@post
        }
        val trackInventoryUsageRequest = call.receive<TrackInventoryUsageRequest>()
        val updatedInventoryItem = inventoryService.trackInventoryUsage(
          authContext = authContext,
          inventoryId = inventoryId,
          trackInventoryUsageRequest = trackInventoryUsageRequest,
        )
        if (updatedInventoryItem != null) {
          call.respond(HttpStatusCode.OK, success(updatedInventoryItem))
        } else {
          call.respond(
            HttpStatusCode.InternalServerError,
            failure("Failed to track inventory usage")
          )
        }
      }
    }
  }
}

