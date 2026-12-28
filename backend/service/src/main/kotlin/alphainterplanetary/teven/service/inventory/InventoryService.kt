package alphainterplanetary.teven.service.inventory

import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.inventory.CreateInventoryItemRequest
import alphainterplanetary.teven.api.model.inventory.InventoryItemResponse
import alphainterplanetary.teven.api.model.inventory.TrackInventoryUsageRequest
import alphainterplanetary.teven.api.model.inventory.UpdateInventoryItemRequest
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.AuthorizationException
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.inventory.InventoryDao
import alphainterplanetary.teven.data.inventory.InventoryStatusFilter
import alphainterplanetary.teven.service.audit.AuditService
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class InventoryService(
  private val inventoryDao: InventoryDao,
  private val auditService: AuditService,
) {
  suspend fun getInventoryItems(
    authContext: AuthContext,
    organizationId: Int? = null,
    search: String? = null,
    limit: Int? = null,
    offset: Long? = null,
    sortBy: String? = null,
    sortOrder: String? = null,
    status: String? = null,
  ): PaginatedResponse<InventoryItemResponse> {
    val canViewGlobal = authContext.hasPermission(Permission.VIEW_INVENTORY_GLOBAL)
    val orgIdToUse = if (canViewGlobal) {
      organizationId
    } else {
      authContext.organizationId
    }

    val canRequestDeactivated =
      canViewGlobal ||
        authContext.hasPermission(Permission.MANAGE_INVENTORY_GLOBAL) ||
        authContext.hasPermission(Permission.MANAGE_INVENTORY_ORGANIZATION)

    val statusFilter = if (canRequestDeactivated) {
      when (status?.lowercase()) {
        "deactivated", "deleted", "inactive" -> InventoryStatusFilter.DEACTIVATED
        "all" -> InventoryStatusFilter.ALL
        else -> InventoryStatusFilter.ACTIVE
      }
    } else {
      InventoryStatusFilter.ACTIVE
    }

    return inventoryDao.getInventoryItems(
      organizationId = orgIdToUse,
      search = search,
      limit = limit,
      offset = offset,
      sortBy = sortBy,
      sortOrder = sortOrder,
      status = statusFilter,
    )
  }

  suspend fun getAllInventoryItems(authContext: AuthContext, organizationId: Int? = null): List<InventoryItemResponse> {
    val orgIdToUse = if (authContext.hasPermission(Permission.VIEW_INVENTORY_GLOBAL)) {
      organizationId
    } else {
      authContext.organizationId
    }

    return if (orgIdToUse != null) {
      inventoryDao.getAllInventoryItemsByOrganization(orgIdToUse)
    } else {
      inventoryDao.getAllInventoryItems()
    }
  }

  suspend fun getInventoryItemById(authContext: AuthContext, inventoryId: Int): InventoryItemResponse? {
    val isGlobalViewer = authContext.hasPermission(Permission.VIEW_INVENTORY_GLOBAL)
    val isGlobalManager = authContext.hasPermission(Permission.MANAGE_INVENTORY_GLOBAL)
    val isOrgManager = authContext.hasPermission(Permission.MANAGE_INVENTORY_ORGANIZATION)
    val canViewDeactivated = isGlobalViewer || isGlobalManager || isOrgManager

    val inventoryItem = inventoryDao.getInventoryItemById(inventoryId, includeDeactivated = canViewDeactivated)
      ?: return null

    val sameOrg = inventoryItem.organization.organizationId == authContext.organizationId
    if (!isGlobalViewer && !sameOrg) return null

    if (inventoryItem.deletedAt != null) {
      val allowed = isGlobalViewer || isGlobalManager || (isOrgManager && sameOrg)
      if (!allowed) return null
    }

    return inventoryItem
  }

  suspend fun createInventoryItem(authContext: AuthContext, createInventoryItemRequest: CreateInventoryItemRequest): InventoryItemResponse {
    val organizationIdToUse = if (authContext.hasPermission(Permission.MANAGE_INVENTORY_GLOBAL)) {
      createInventoryItemRequest.organizationId
        ?: throw IllegalArgumentException("organizationId is required for MANAGE_INVENTORY_GLOBAL users")
    } else {
      authContext.organizationId
    }

    // Create a new request with the determined organizationId
    val requestWithOrgId = createInventoryItemRequest.copy(organizationId = organizationIdToUse)

    val created = inventoryDao.createInventoryItem(requestWithOrgId)
    auditService.record(
      authContext = authContext,
      organizationId = created.organization.organizationId,
      entityType = AuditEntityType.INVENTORY_ITEM,
      entityId = created.inventoryId,
      action = AuditAction.CREATE,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Created inventory item"))
        put("name", JsonPrimitive(created.name))
      },
    )
    return created
  }

  suspend fun updateInventoryItem(
    authContext: AuthContext,
    inventoryId: Int,
    updateInventoryItemRequest: UpdateInventoryItemRequest,
  ): InventoryItemResponse? {
    // Check if the inventory item belongs to the user's organization or if the user has MANAGE_INVENTORY_GLOBAL
    val inventoryItem = inventoryDao.getInventoryItemById(inventoryId, includeDeactivated = true)
      ?: return null // Inventory item not found
    if (inventoryItem.deletedAt != null) return null

    if (!authContext.hasPermission(Permission.MANAGE_INVENTORY_GLOBAL) && inventoryItem.organization.organizationId != authContext.organizationId) {
      throw IllegalAccessException("User not authorized to update inventory items outside their organization")
    }

    // If MANAGE_INVENTORY_GLOBAL, allow organizationId to be updated, otherwise ensure it's not changed
    val requestWithOrgId = if (authContext.hasPermission(Permission.MANAGE_INVENTORY_GLOBAL)) {
      updateInventoryItemRequest
    } else {
      if (updateInventoryItemRequest.organizationId != null && updateInventoryItemRequest.organizationId != inventoryItem.organization.organizationId) {
        throw IllegalArgumentException("Non-MANAGE_INVENTORY_GLOBAL users cannot change inventory item organizationId")
      }
      updateInventoryItemRequest.copy(organizationId = inventoryItem.organization.organizationId)
    }

    val updated = inventoryDao.updateInventoryItem(inventoryId, requestWithOrgId)
    if (updated != null) {
      val changes = inventoryChanges(before = inventoryItem, after = updated)
      if (changes.isNotEmpty()) {
        auditService.record(
          authContext = authContext,
          organizationId = updated.organization.organizationId,
          entityType = AuditEntityType.INVENTORY_ITEM,
          entityId = inventoryId,
          action = AuditAction.UPDATE,
          details = buildJsonObject {
            put("version", JsonPrimitive(1))
            put("summary", JsonPrimitive("Updated inventory item"))
            put("changes", JsonObject(changes))
          },
        )
      }
    }
    return updated
  }

  suspend fun deactivateInventoryItem(authContext: AuthContext, inventoryId: Int): Boolean {
    val inventoryItem = inventoryDao.getInventoryItemById(inventoryId, includeDeactivated = true)
      ?: return false // Inventory item not found

    if (!authContext.hasPermission(Permission.MANAGE_INVENTORY_GLOBAL) && inventoryItem.organization.organizationId != authContext.organizationId) {
      throw IllegalAccessException("User not authorized to delete inventory items outside their organization")
    }
    if (inventoryItem.deletedAt != null) return true
    val deactivated = inventoryDao.deactivateInventoryItem(inventoryId)
    if (deactivated) {
      auditService.record(
        authContext = authContext,
        organizationId = inventoryItem.organization.organizationId,
        entityType = AuditEntityType.INVENTORY_ITEM,
        entityId = inventoryId,
        action = AuditAction.DELETE,
        details = buildJsonObject {
          put("version", JsonPrimitive(1))
          put("summary", JsonPrimitive("Deactivated inventory item"))
          put("name", JsonPrimitive(inventoryItem.name))
        },
      )
    }
    return deactivated
  }

  suspend fun restoreInventoryItem(authContext: AuthContext, inventoryId: Int): InventoryItemResponse? {
    val inventoryItem = inventoryDao.getInventoryItemById(inventoryId, includeDeactivated = true)
      ?: return null
    val canManageGlobal = authContext.hasPermission(Permission.MANAGE_INVENTORY_GLOBAL)
    if (!canManageGlobal) {
      val canManageOrg = authContext.hasPermission(Permission.MANAGE_INVENTORY_ORGANIZATION)
      val sameOrg = canManageOrg && inventoryItem.organization.organizationId == authContext.organizationId
      if (!sameOrg) {
        throw AuthorizationException(HttpStatusCode.Forbidden, "Not authorized to restore this inventory item.")
      }
    }
    if (inventoryItem.deletedAt == null) return inventoryItem
    inventoryDao.restoreInventoryItem(inventoryId)
    val restored = inventoryDao.getInventoryItemById(inventoryId, includeDeactivated = false)
    if (restored != null) {
      auditService.record(
        authContext = authContext,
        organizationId = restored.organization.organizationId,
        entityType = AuditEntityType.INVENTORY_ITEM,
        entityId = inventoryId,
        action = AuditAction.RESTORE,
        details = buildJsonObject {
          put("version", JsonPrimitive(1))
          put("summary", JsonPrimitive("Restored inventory item"))
          put("name", JsonPrimitive(restored.name))
        },
      )
    }
    return restored
  }

  suspend fun deleteInventoryItem(authContext: AuthContext, inventoryId: Int): Boolean =
    deactivateInventoryItem(authContext, inventoryId)

  suspend fun trackInventoryUsage(
    authContext: AuthContext,
    inventoryId: Int,
    trackInventoryUsageRequest: TrackInventoryUsageRequest,
  ): InventoryItemResponse? {
    val inventoryItem = inventoryDao.getInventoryItemById(inventoryId, includeDeactivated = true)
      ?: throw IllegalArgumentException("Inventory item not found")
    if (inventoryItem.deletedAt != null) {
      throw IllegalArgumentException("Inventory item not found")
    }

    if (!authContext.hasPermission(Permission.MANAGE_INVENTORY_ORGANIZATION) && inventoryItem.organization.organizationId != authContext.organizationId) {
      throw IllegalAccessException("User not authorized to track inventory usage for items outside their organization")
    }
    return inventoryDao.trackInventoryUsage(inventoryId, trackInventoryUsageRequest)
  }

  private fun inventoryChanges(before: InventoryItemResponse, after: InventoryItemResponse): Map<String, JsonObject> {
    val changes = linkedMapOf<String, JsonObject>()

    fun scalar(name: String, old: Any?, new: Any?) {
      if (old != new) {
        changes[name] = buildJsonObject {
          put("from", jsonValue(old))
          put("to", jsonValue(new))
        }
      }
    }

    scalar("name", before.name, after.name)
    scalar("description", before.description, after.description)
    scalar("quantity", before.quantity, after.quantity)
    if (before.organization.organizationId != after.organization.organizationId) {
      changes["organization"] = buildJsonObject {
        put("from", buildJsonObject {
          put("id", JsonPrimitive(before.organization.organizationId))
          put("name", JsonPrimitive(before.organization.name))
        })
        put("to", buildJsonObject {
          put("id", JsonPrimitive(after.organization.organizationId))
          put("name", JsonPrimitive(after.organization.name))
        })
      }
    }
    return changes
  }

  private fun jsonValue(value: Any?): kotlinx.serialization.json.JsonElement = when (value) {
    null -> JsonNull
    is String -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    else -> JsonPrimitive(value.toString())
  }
}
