package alphainterplanetary.teven.service.audit

import alphainterplanetary.teven.api.model.audit.AuditLogEntryResponse
import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.core.BadRequestException
import alphainterplanetary.teven.core.audit.AuditEntityActor
import alphainterplanetary.teven.core.audit.AuditEntry
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.audit.AuditDao
import kotlinx.serialization.json.JsonObject

class AuditService(
  private val auditDao: AuditDao,
) {
  suspend fun record(
    authContext: AuthContext?,
    organizationId: Int?,
    entityType: String,
    entityId: Int,
    action: String,
    details: JsonObject? = null,
  ): AuditEntry = auditDao.record(
    actorUserId = authContext?.userId,
    organizationId = organizationId,
    entityType = entityType,
    entityId = entityId,
    action = action,
    details = details,
  )

  suspend fun recordForActor(
    actorUserId: Int?,
    organizationId: Int?,
    entityType: String,
    entityId: Int,
    action: String,
    details: JsonObject? = null,
  ): AuditEntry = auditDao.record(
    actorUserId = actorUserId,
    organizationId = organizationId,
    entityType = entityType,
    entityId = entityId,
    action = action,
    details = details,
  )

  suspend fun list(
    authContext: AuthContext,
    organizationId: Int?,
    entityType: String?,
    entityId: Int?,
    action: String?,
    limit: Int?,
    offset: Int?,
  ): PaginatedResponse<AuditLogEntryResponse> {
    val scopedOrgId = resolveOrganizationScope(authContext, organizationId)
    val appliedLimit = (limit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
    val appliedOffset = (offset ?: 0).coerceAtLeast(0)
    val page = auditDao.list(
      organizationId = scopedOrgId,
      entityType = entityType,
      entityId = entityId,
      action = action,
      limit = appliedLimit,
      offset = appliedOffset,
    )
    return PaginatedResponse(
      items = page.items.map { it.toResponse() },
      total = page.total.toLong(),
      offset = page.offset.toLong(),
      limit = page.limit,
    )
  }

  suspend fun getLatestActorsForEntities(
    entityType: String,
    entityIds: List<Int>,
    action: String,
  ): Map<Int, AuditEntityActor> = auditDao.getLatestActorsForEntities(entityType, entityIds, action)

  private fun resolveOrganizationScope(authContext: AuthContext, requestedOrganizationId: Int?): Int {
    val hasGlobal = authContext.hasPermission(Permission.VIEW_AUDIT_GLOBAL)
    val hasOrg = authContext.hasPermission(Permission.VIEW_AUDIT_ORGANIZATION)
    if (!hasGlobal && !hasOrg) {
      throw IllegalAccessException("User not authorized to view audit logs")
    }
    if (hasGlobal) {
      return requestedOrganizationId
        ?: throw BadRequestException("organizationId is required")
    }
    val orgId = requestedOrganizationId ?: authContext.organizationId
    if (orgId != authContext.organizationId) {
      throw IllegalAccessException("User not authorized to view audit logs for other organizations")
    }
    return orgId
  }

  private fun AuditEntry.toResponse(): AuditLogEntryResponse = AuditLogEntryResponse(
    id = id,
    actorUserId = actorUserId,
    actorDisplayName = actorDisplayName,
    actorUsername = actorUsername,
    actorDeleted = actorDeleted,
    organizationId = organizationId,
    entityType = entityType,
    entityId = entityId,
    action = action,
    details = details,
    createdAt = createdAt.toString(),
  )

  companion object {
    const val DEFAULT_LIMIT = 25
    const val MAX_LIMIT = 100
  }
}
