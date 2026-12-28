package alphainterplanetary.teven.service.customer

import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.customer.CreateCustomerRequest
import alphainterplanetary.teven.api.model.customer.CustomerResponse
import alphainterplanetary.teven.api.model.customer.UpdateCustomerRequest
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.AuthorizationException
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.customer.CustomerDao
import alphainterplanetary.teven.data.customer.CustomerStatusFilter
import alphainterplanetary.teven.service.audit.AuditService
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class CustomerService(
  private val customerDao: CustomerDao,
  private val auditService: AuditService,
) {
  suspend fun getCustomers(
    authContext: AuthContext,
    organizationId: Int? = null,
    search: String? = null,
    limit: Int? = null,
    offset: Long? = null,
    sortBy: String? = null,
    sortOrder: String? = null,
    status: String? = null,
  ): PaginatedResponse<CustomerResponse> {
    val canViewGlobal = authContext.hasPermission(Permission.VIEW_CUSTOMERS_GLOBAL)
    val orgIdToUse = if (canViewGlobal) organizationId else authContext.organizationId

    val canRequestDeactivated =
      canViewGlobal ||
        authContext.hasPermission(Permission.MANAGE_CUSTOMERS_GLOBAL) ||
        authContext.hasPermission(Permission.MANAGE_CUSTOMERS_ORGANIZATION)

    val statusFilter = if (canRequestDeactivated) {
      when (status?.lowercase()) {
        "deactivated", "deleted", "inactive" -> CustomerStatusFilter.DEACTIVATED
        "all" -> CustomerStatusFilter.ALL
        else -> CustomerStatusFilter.ACTIVE
      }
    } else {
      CustomerStatusFilter.ACTIVE
    }

    return customerDao.getCustomers(
      organizationId = orgIdToUse,
      search = search,
      limit = limit,
      offset = offset,
      sortBy = sortBy,
      sortOrder = sortOrder,
      status = statusFilter,
    )
  }

  suspend fun getAllCustomers(authContext: AuthContext, organizationId: Int? = null): List<CustomerResponse> {
    val canViewGlobal = authContext.hasPermission(Permission.VIEW_CUSTOMERS_GLOBAL)
    val orgIdToUse = if (canViewGlobal) organizationId else authContext.organizationId

    return if (orgIdToUse != null) {
      customerDao.getAllCustomersByOrganization(orgIdToUse)
    } else {
      customerDao.getAllCustomers()
    }
  }

  suspend fun getCustomerById(authContext: AuthContext, customerId: Int): CustomerResponse? {
    val isGlobalViewer = authContext.hasPermission(Permission.VIEW_CUSTOMERS_GLOBAL)
    val isGlobalManager = authContext.hasPermission(Permission.MANAGE_CUSTOMERS_GLOBAL)
    val isOrgManager = authContext.hasPermission(Permission.MANAGE_CUSTOMERS_ORGANIZATION)
    val canViewDeactivated = isGlobalViewer || isGlobalManager || isOrgManager

    val customer = customerDao.getCustomerById(customerId, includeDeactivated = canViewDeactivated)
      ?: return null

    val sameOrg = customer.organization.organizationId == authContext.organizationId
    if (!isGlobalViewer && !sameOrg) return null

    if (customer.deletedAt != null) {
      val allowed = isGlobalViewer || isGlobalManager || (isOrgManager && sameOrg)
      if (!allowed) return null
    }

    return customer
  }

  suspend fun createCustomer(authContext: AuthContext, createCustomerRequest: CreateCustomerRequest): CustomerResponse {
    val organizationIdToUse = if (authContext.hasPermission(Permission.MANAGE_CUSTOMERS_GLOBAL)) {
      createCustomerRequest.organizationId
        ?: throw IllegalArgumentException("organizationId is required for MANAGE_CUSTOMERS_GLOBAL users")
    } else {
      authContext.organizationId
    }

    val requestWithOrgId = createCustomerRequest.copy(organizationId = organizationIdToUse)
    val created = customerDao.createCustomer(requestWithOrgId)
    auditService.record(
      authContext = authContext,
      organizationId = created.organization.organizationId,
      entityType = AuditEntityType.CUSTOMER,
      entityId = created.customerId,
      action = AuditAction.CREATE,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Created customer"))
        put("name", JsonPrimitive(created.name))
      },
    )
    return created
  }

  suspend fun updateCustomer(
    authContext: AuthContext,
    customerId: Int,
    updateCustomerRequest: UpdateCustomerRequest,
  ): CustomerResponse? {
    val customer = customerDao.getCustomerById(customerId, includeDeactivated = true)
      ?: return null
    if (customer.deletedAt != null) return null

    if (!authContext.hasPermission(Permission.MANAGE_CUSTOMERS_GLOBAL) &&
      customer.organization.organizationId != authContext.organizationId
    ) {
      throw IllegalAccessException("User not authorized to update customers outside their organization")
    }

    val requestWithOrgId = if (authContext.hasPermission(Permission.MANAGE_CUSTOMERS_GLOBAL)) {
      updateCustomerRequest
    } else {
      if (updateCustomerRequest.organizationId != null &&
        updateCustomerRequest.organizationId != customer.organization.organizationId
      ) {
        throw IllegalArgumentException("Non-MANAGE_CUSTOMERS_GLOBAL users cannot change customer organizationId")
      }
      updateCustomerRequest.copy(organizationId = customer.organization.organizationId)
    }

    val updated = customerDao.updateCustomer(customerId, requestWithOrgId)
    if (updated != null) {
      val changes = customerChanges(before = customer, after = updated)
      if (changes.isNotEmpty()) {
        auditService.record(
          authContext = authContext,
          organizationId = updated.organization.organizationId,
          entityType = AuditEntityType.CUSTOMER,
          entityId = customerId,
          action = AuditAction.UPDATE,
          details = buildJsonObject {
            put("version", JsonPrimitive(1))
            put("summary", JsonPrimitive("Updated customer"))
            put("changes", JsonObject(changes))
          },
        )
      }
    }
    return updated
  }

  suspend fun deactivateCustomer(authContext: AuthContext, customerId: Int): Boolean {
    val customer = customerDao.getCustomerById(customerId, includeDeactivated = true)
      ?: return false
    if (!authContext.hasPermission(Permission.MANAGE_CUSTOMERS_GLOBAL) &&
      customer.organization.organizationId != authContext.organizationId
    ) {
      throw IllegalAccessException("User not authorized to delete customers outside their organization")
    }
    if (customer.deletedAt != null) return true
    val deactivated = customerDao.deactivateCustomer(customerId)
    if (deactivated) {
      auditService.record(
        authContext = authContext,
        organizationId = customer.organization.organizationId,
        entityType = AuditEntityType.CUSTOMER,
        entityId = customerId,
        action = AuditAction.DELETE,
        details = buildJsonObject {
          put("version", JsonPrimitive(1))
          put("summary", JsonPrimitive("Deactivated customer"))
          put("name", JsonPrimitive(customer.name))
        },
      )
    }
    return deactivated
  }

  suspend fun restoreCustomer(authContext: AuthContext, customerId: Int): CustomerResponse? {
    val customer = customerDao.getCustomerById(customerId, includeDeactivated = true)
      ?: return null
    val canManageGlobal = authContext.hasPermission(Permission.MANAGE_CUSTOMERS_GLOBAL)
    if (!canManageGlobal) {
      val canManageOrg = authContext.hasPermission(Permission.MANAGE_CUSTOMERS_ORGANIZATION)
      val sameOrg = canManageOrg && customer.organization.organizationId == authContext.organizationId
      if (!sameOrg) {
        throw AuthorizationException(HttpStatusCode.Forbidden, "Not authorized to restore this customer.")
      }
    }
    if (customer.deletedAt == null) return customer
    customerDao.restoreCustomer(customerId)
    val restored = customerDao.getCustomerById(customerId, includeDeactivated = false)
    if (restored != null) {
      auditService.record(
        authContext = authContext,
        organizationId = restored.organization.organizationId,
        entityType = AuditEntityType.CUSTOMER,
        entityId = customerId,
        action = AuditAction.RESTORE,
        details = buildJsonObject {
          put("version", JsonPrimitive(1))
          put("summary", JsonPrimitive("Restored customer"))
          put("name", JsonPrimitive(restored.name))
        },
      )
    }
    return restored
  }

  // Backward-compatible name used by existing callers/routes; now performs deactivation.
  suspend fun deleteCustomer(authContext: AuthContext, customerId: Int): Boolean =
    deactivateCustomer(authContext, customerId)

  private fun customerChanges(before: CustomerResponse, after: CustomerResponse): Map<String, JsonObject> {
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
    scalar("phone", before.phone, after.phone)
    scalar("address", before.address, after.address)
    scalar("notes", before.notes, after.notes)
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
