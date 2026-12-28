package alphainterplanetary.teven.core.audit

import java.time.Instant
import kotlinx.serialization.json.JsonObject

data class AuditEntry(
  val id: Int,
  val actorUserId: Int?,
  val actorDisplayName: String?,
  val actorUsername: String?,
  val actorDeleted: Boolean,
  val organizationId: Int?,
  val entityType: String,
  val entityId: Int,
  val action: String,
  val details: JsonObject?,
  val createdAt: Instant,
)

object AuditEntityType {
  const val CUSTOMER = "CUSTOMER"
  const val EVENT = "EVENT"
  const val INVENTORY_ITEM = "INVENTORY_ITEM"
  const val INVITATION = "INVITATION"
  const val ORGANIZATION = "ORGANIZATION"
  const val USER = "USER"
}

object AuditAction {
  const val CREATE = "CREATE"
  const val UPDATE = "UPDATE"
  const val DELETE = "DELETE"
  const val RESTORE = "RESTORE"
  const val REVOKE = "REVOKE"
  const val ACCEPT = "ACCEPT"
  const val LOGIN = "LOGIN"
}
