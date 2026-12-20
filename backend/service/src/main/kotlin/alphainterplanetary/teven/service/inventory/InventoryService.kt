package alphainterplanetary.teven.service.inventory

import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.inventory.CreateInventoryItemRequest
import alphainterplanetary.teven.api.model.inventory.InventoryItemResponse
import alphainterplanetary.teven.api.model.inventory.TrackInventoryUsageRequest
import alphainterplanetary.teven.api.model.inventory.UpdateInventoryItemRequest
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.AuthorizationException
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.inventory.InventoryDao
import alphainterplanetary.teven.data.inventory.InventoryStatusFilter
import io.ktor.http.HttpStatusCode

class InventoryService(private val inventoryDao: InventoryDao) {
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

    return inventoryDao.createInventoryItem(requestWithOrgId)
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

    return inventoryDao.updateInventoryItem(inventoryId, requestWithOrgId)
  }

  suspend fun deactivateInventoryItem(authContext: AuthContext, inventoryId: Int): Boolean {
    val inventoryItem = inventoryDao.getInventoryItemById(inventoryId, includeDeactivated = true)
      ?: return false // Inventory item not found

    if (!authContext.hasPermission(Permission.MANAGE_INVENTORY_GLOBAL) && inventoryItem.organization.organizationId != authContext.organizationId) {
      throw IllegalAccessException("User not authorized to delete inventory items outside their organization")
    }
    if (inventoryItem.deletedAt != null) return true
    return inventoryDao.deactivateInventoryItem(inventoryId)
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
    return inventoryDao.getInventoryItemById(inventoryId, includeDeactivated = false)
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
}
