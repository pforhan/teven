package alphainterplanetary.teven.data.audit

import alphainterplanetary.teven.data.organization.Organizations
import alphainterplanetary.teven.data.user.Users
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.javatime.CurrentTimestampWithTimeZone
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.json.jsonb

/**
 * Append-only audit/event log.
 *
 * CRUD entities keep only their own lifecycle state (for example `deletedAt`);
 * actor identity and action history live here. `details` holds optional
 * structured JSON for action-specific context.
 *
 * No automatic retention/purge is applied; retention policy is a follow-up.
 */
object AuditLogs : IntIdTable("audit_logs") {
  val actorUserId = reference("actor_user_id", Users.id).nullable()
  val organizationId = reference("organization_id", Organizations.id).nullable()
  val entityType = varchar("entity_type", 64)
  val entityId = integer("entity_id")
  val action = varchar("action", 64)
  val details = jsonb<JsonObject>("details", Json).nullable()
  val createdAt = timestampWithTimeZone("created_at").defaultExpression(CurrentTimestampWithTimeZone)

  init {
    // Supports latest-per-entity action lookups (trash lists / "deleted by").
    index("audit_logs_entity_action_created_at_idx", false, entityType, entityId, action, createdAt)
    index("audit_logs_org_created_at_idx", false, organizationId, createdAt)
  }
}
