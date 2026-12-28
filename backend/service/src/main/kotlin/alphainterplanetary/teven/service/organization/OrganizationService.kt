package alphainterplanetary.teven.service.organization

import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.organization.CreateOrganizationRequest
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.api.model.organization.UpdateOrganizationRequest
import alphainterplanetary.teven.core.BadRequestException
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.AuthorizationException
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.core.service.UserService
import alphainterplanetary.teven.data.organization.OrganizationDao
import alphainterplanetary.teven.data.organization.OrganizationStatusFilter
import alphainterplanetary.teven.service.audit.AuditService
import io.ktor.http.HttpStatusCode
import java.time.ZoneId
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class OrganizationService(
  private val organizationDao: OrganizationDao,
  private val userService: UserService,
  private val auditService: AuditService,
) {
  suspend fun getOrganizations(
    search: String? = null,
    limit: Int? = null,
    offset: Long? = null,
    sortBy: String? = null,
    sortOrder: String? = null,
    status: String? = null,
  ): PaginatedResponse<OrganizationResponse> {
    val statusFilter = parseStatus(status)
    return organizationDao.getOrganizations(
      search = search,
      limit = limit,
      offset = offset,
      sortBy = sortBy,
      sortOrder = sortOrder,
      status = statusFilter,
    )
  }

  suspend fun createOrganization(
    authContext: AuthContext,
    request: CreateOrganizationRequest,
  ): OrganizationResponse {
    val timezone = resolveTimezone(request.timezone)
    val created = organizationDao.createOrganization(request, timezone)
    auditService.record(
      authContext = authContext,
      organizationId = created.organizationId,
      entityType = AuditEntityType.ORGANIZATION,
      entityId = created.organizationId,
      action = AuditAction.CREATE,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Created organization"))
        put("name", JsonPrimitive(created.name))
        put("timezone", JsonPrimitive(created.timezone))
        put("contactInformation", JsonPrimitive(created.contactInformation))
      },
    )
    return created
  }

  suspend fun getAllOrganizations(): List<OrganizationResponse> {
    return organizationDao.getAllOrganizations()
  }

  suspend fun getOrganizationById(organizationId: Int, callerId: Int): OrganizationResponse? {
    val context = userService.getUserContext(callerId)
    val isGlobal = canAccessGlobal(
      context = context,
      globalPermission = Permission.VIEW_ORGANIZATIONS_GLOBAL,
      organizationScopedPermission = Permission.MANAGE_ORGANIZATION,
      organizationId = organizationId,
    )
    if (!isGlobal.allowed) {
      throw AuthorizationException(
        code = HttpStatusCode.Forbidden,
        message = "User does not have permission to view this organization."
      )
    }
    // Superadmins/global org viewers can view deleted orgs (for management/trash views).
    // Org-scoped own-org access is only for active orgs.
    val includeDeactivated = isGlobal.hasGlobal
    val organization = organizationDao.getOrganizationById(
      organizationId = organizationId,
      includeDeactivated = includeDeactivated,
    )
    // If a global viewer asks for a deleted org by id, allow it. If an org-scoped
    // caller somehow reached here for a non-active org, treat as not found.
    if (organization?.deletedAt != null && !isGlobal.hasGlobal) return null
    return organization
  }

  suspend fun getOrganizationZone(organizationId: Int): String? =
    organizationDao.getOrganizationById(organizationId)?.timezone

  suspend fun updateOrganization(
    organizationId: Int,
    request: UpdateOrganizationRequest,
    authContext: AuthContext,
  ): OrganizationResponse? {
    val context = userService.getUserContext(authContext.userId)
    val access = canAccessGlobal(
      context = context,
      globalPermission = Permission.MANAGE_ORGANIZATIONS_GLOBAL,
      organizationScopedPermission = Permission.MANAGE_ORGANIZATION,
      organizationId = organizationId,
    )
    if (!access.allowed) {
      throw AuthorizationException(
        code = HttpStatusCode.Forbidden,
        message = "User does not have permission to update this organization."
      )
    }
    resolveTimezone(request.timezone)
    val existing = organizationDao.getOrganizationById(organizationId, includeDeactivated = true)
      ?: return null
    if (existing.deletedAt != null) {
      throw BadRequestException("Organization is deactivated and cannot be edited. Restore it first.")
    }
    val updated = organizationDao.updateOrganization(organizationId, request)
    if (updated != null) {
      val changes = organizationChanges(before = existing, after = updated)
      if (changes.isNotEmpty()) {
        auditService.record(
          authContext = authContext,
          organizationId = updated.organizationId,
          entityType = AuditEntityType.ORGANIZATION,
          entityId = organizationId,
          action = AuditAction.UPDATE,
          details = buildJsonObject {
            put("version", JsonPrimitive(1))
            put("summary", JsonPrimitive("Updated organization"))
            put("changes", JsonObject(changes))
          },
        )
      }
    }
    return updated
  }

  suspend fun deleteOrganization(organizationId: Int, authContext: AuthContext): Boolean {
    val context = userService.getUserContext(authContext.userId)
    if (!context.permissions.contains(Permission.MANAGE_ORGANIZATIONS_GLOBAL.name)) {
      throw AuthorizationException(
        code = HttpStatusCode.Forbidden,
        message = "User does not have permission to delete organizations."
      )
    }
    if (context.user.organization.organizationId == organizationId) {
      throw BadRequestException("You cannot delete your own organization.")
    }
    val organization = organizationDao.getOrganizationById(organizationId, includeDeactivated = true)
      ?: return false
    if (organization.name == "Teven") {
      throw BadRequestException("The Teven organization cannot be deleted.")
    }
    if (organization.deletedAt != null) return true
    val deactivated = organizationDao.deactivateOrganization(organizationId)
    if (deactivated) {
      auditService.record(
        authContext = authContext,
        organizationId = organization.organizationId,
        entityType = AuditEntityType.ORGANIZATION,
        entityId = organizationId,
        action = AuditAction.DELETE,
        details = buildJsonObject {
          put("version", JsonPrimitive(1))
          put("summary", JsonPrimitive("Disabled organization"))
          put("name", JsonPrimitive(organization.name))
        },
      )
    }
    return deactivated
  }

  suspend fun restoreOrganization(organizationId: Int, authContext: AuthContext): OrganizationResponse? {
    val context = userService.getUserContext(authContext.userId)
    if (!context.permissions.contains(Permission.MANAGE_ORGANIZATIONS_GLOBAL.name)) {
      throw AuthorizationException(
        code = HttpStatusCode.Forbidden,
        message = "User does not have permission to restore organizations."
      )
    }
    val organization = organizationDao.getOrganizationById(organizationId, includeDeactivated = true)
      ?: return null
    if (organization.deletedAt == null) return organization
    organizationDao.restoreOrganization(organizationId)
    val restored = organizationDao.getOrganizationById(organizationId, includeDeactivated = false)
    if (restored != null) {
      auditService.record(
        authContext = authContext,
        organizationId = restored.organizationId,
        entityType = AuditEntityType.ORGANIZATION,
        entityId = organizationId,
        action = AuditAction.RESTORE,
        details = buildJsonObject {
          put("version", JsonPrimitive(1))
          put("summary", JsonPrimitive("Restored organization"))
          put("name", JsonPrimitive(restored.name))
        },
      )
    }
    return restored
  }

  suspend fun assignUserToOrganization(userId: Int, organizationId: Int, callerId: Int): Boolean {
    val callerPermissions = userService.getUserContext(callerId).permissions

    if (callerPermissions.contains(Permission.MANAGE_USERS_GLOBAL.name)) {
      return organizationDao.assignUserToOrganization(userId, organizationId)
    }

    if (callerPermissions.contains(Permission.MANAGE_USERS_ORGANIZATION.name)) {
      val callerOrganizationId =
        userService.getUserContext(callerId).user.organization.organizationId
      if (callerOrganizationId == organizationId) {
        return organizationDao.assignUserToOrganization(userId, organizationId)
      }
    }

    throw AuthorizationException(
      code = HttpStatusCode.Forbidden,
      message = "User does not have permission to assign users to this organization."
    )
  }

  suspend fun isOrganizationDisabled(organizationId: Int): Boolean =
    organizationDao.getOrganizationById(organizationId, includeDeactivated = true)?.deletedAt != null

  private data class AccessDecision(
    val allowed: Boolean,
    val hasGlobal: Boolean,
  )

  /**
   * Whether the caller may act on [organizationId]: they hold the global
   * permission, or they hold the organization-scoped one and the organization is
   * theirs. The organization-scoped permission is its own door — today, setting
   * their organization's home time zone — so the scoping lives here rather than
   * in a route-level permission alone.
   */
  private fun canAccessGlobal(
    context: alphainterplanetary.teven.api.model.auth.LoggedInContextResponse,
    globalPermission: Permission,
    organizationScopedPermission: Permission,
    organizationId: Int,
  ): AccessDecision {
    if (context.permissions.contains(globalPermission.name)) {
      return AccessDecision(allowed = true, hasGlobal = true)
    }
    if (!context.permissions.contains(organizationScopedPermission.name)) {
      return AccessDecision(allowed = false, hasGlobal = false)
    }
    return AccessDecision(
      allowed = context.user.organization.organizationId == organizationId,
      hasGlobal = false,
    )
  }

  private fun parseStatus(status: String?): OrganizationStatusFilter = when (status?.lowercase()) {
    null, "", "active" -> OrganizationStatusFilter.ACTIVE
    "deleted", "deactivated", "disabled" -> OrganizationStatusFilter.DELETED
    "all" -> OrganizationStatusFilter.ALL
    else -> throw BadRequestException("Invalid status filter: $status")
  }

  /**
   * An organization has a home time zone, and an event is read in the zone it
   * was scheduled in. The zone travels with the organization; it is required on
   * create and update, and the server owns the validation.
   */
  private fun resolveTimezone(timezone: String): String {
    if (!ZoneId.getAvailableZoneIds().contains(timezone)) {
      throw BadRequestException("Unknown time zone: $timezone")
    }
    return timezone
  }

  private fun organizationChanges(
    before: OrganizationResponse,
    after: OrganizationResponse,
  ): Map<String, JsonObject> {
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
    scalar("contactInformation", before.contactInformation, after.contactInformation)
    scalar("timezone", before.timezone, after.timezone)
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
