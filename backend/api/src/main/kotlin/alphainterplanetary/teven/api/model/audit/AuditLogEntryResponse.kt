package alphainterplanetary.teven.api.model.audit

import kotlinx.serialization.Serializable

@Serializable
data class AuditLogEntryResponse(
  val id: Int,
  val actorUserId: Int? = null,
  val actorDisplayName: String? = null,
  val actorUsername: String? = null,
  val actorDeleted: Boolean = false,
  val organizationId: Int? = null,
  val entityType: String,
  val entityId: Int,
  val action: String,
  val details: String? = null,
  val createdAt: String,
)
