package alphainterplanetary.teven.core.audit

import java.time.Instant

/**
 * Latest actor info for an entity/action pair, used to enrich trash/deleted lists
 * without storing actor columns on CRUD entity rows.
 */
data class AuditEntityActor(
  val entityType: String,
  val entityId: Int,
  val action: String,
  val actorUserId: Int?,
  val actorDisplayName: String?,
  val actorUsername: String?,
  val actorDeleted: Boolean,
  val createdAt: Instant,
)
