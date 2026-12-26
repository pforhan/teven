package alphainterplanetary.teven.data.audit

import alphainterplanetary.teven.core.audit.AuditEntityActor
import alphainterplanetary.teven.core.audit.AuditEntry
import alphainterplanetary.teven.data.dbQuery
import alphainterplanetary.teven.data.user.Users
import kotlinx.serialization.json.JsonObject
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneOffset

data class AuditLogPage(
  val items: List<AuditEntry>,
  val total: Int,
  val limit: Int,
  val offset: Int,
)

class AuditDao(
  private val clock: Clock = Clock.systemUTC(),
) {

  private fun toEntry(row: ResultRow): AuditEntry = AuditEntry(
    id = row[AuditLogs.id].value,
    actorUserId = row[AuditLogs.actorUserId]?.value,
    actorDisplayName = row.getOrNull(Users.displayName),
    actorUsername = row.getOrNull(Users.username),
    actorDeleted = row.getOrNull(Users.deletedAt) != null,
    organizationId = row[AuditLogs.organizationId]?.value,
    entityType = row[AuditLogs.entityType],
    entityId = row[AuditLogs.entityId],
    action = row[AuditLogs.action],
    details = row[AuditLogs.details],
    createdAt = row[AuditLogs.createdAt].toInstant(),
  )

  suspend fun record(
    actorUserId: Int?,
    organizationId: Int?,
    entityType: String,
    entityId: Int,
    action: String,
    details: JsonObject? = null,
  ): AuditEntry = dbQuery {
    val now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
    val inserted = AuditLogs.insert {
      it[AuditLogs.actorUserId] = actorUserId?.let { id -> EntityID(id, Users) }
      it[AuditLogs.organizationId] = organizationId?.let { id -> EntityID(id, alphainterplanetary.teven.data.organization.Organizations) }
      it[AuditLogs.entityType] = entityType
      it[AuditLogs.entityId] = entityId
      it[AuditLogs.action] = action
      it[AuditLogs.details] = details
      it[createdAt] = now
    }
    val row = (AuditLogs leftJoin Users)
      .selectAll()
      .where { AuditLogs.id eq inserted[AuditLogs.id] }
      .single()
    toEntry(row)
  }

  suspend fun list(
    organizationId: Int?,
    entityType: String?,
    entityId: Int?,
    action: String?,
    limit: Int,
    offset: Int,
  ): AuditLogPage = dbQuery {
    val conditions = mutableListOf<Op<Boolean>>()
    organizationId?.let { conditions += (AuditLogs.organizationId eq it) }
    entityType?.let { conditions += (AuditLogs.entityType eq it) }
    entityId?.let { conditions += (AuditLogs.entityId eq it) }
    action?.let { conditions += (AuditLogs.action eq it) }
    val where: Op<Boolean>? = conditions.reduceOrNull { acc, op -> acc and op }

    val base = (AuditLogs leftJoin Users).selectAll()
    val filtered = if (where == null) base else base.where { where }
    val total = filtered.count().toInt()
    val items = filtered
      .orderBy(AuditLogs.createdAt to SortOrder.DESC, AuditLogs.id to SortOrder.DESC)
      .limit(limit)
      .offset(offset.toLong())
      .map(::toEntry)
    AuditLogPage(items = items, total = total, limit = limit, offset = offset)
  }

  /**
   * Returns the latest audit actor per entity for the given action.
   * Intended for enriching trash/deleted lists.
   */
  suspend fun getLatestActorsForEntities(
    entityType: String,
    entityIds: List<Int>,
    action: String,
  ): Map<Int, AuditEntityActor> = dbQuery {
    if (entityIds.isEmpty()) return@dbQuery emptyMap()

    val rows = (AuditLogs leftJoin Users)
      .selectAll()
      .where {
        (AuditLogs.entityType eq entityType) and
          (AuditLogs.entityId inList entityIds) and
          (AuditLogs.action eq action)
      }
      .orderBy(AuditLogs.createdAt to SortOrder.DESC, AuditLogs.id to SortOrder.DESC)
      .toList()

    val byEntity = linkedMapOf<Int, AuditEntityActor>()
    for (row in rows) {
      val entityId = row[AuditLogs.entityId]
      if (entityId in byEntity) continue
      byEntity[entityId] = AuditEntityActor(
        entityType = row[AuditLogs.entityType],
        entityId = entityId,
        action = row[AuditLogs.action],
        actorUserId = row[AuditLogs.actorUserId]?.value,
        actorDisplayName = row.getOrNull(Users.displayName),
        actorUsername = row.getOrNull(Users.username),
        actorDeleted = row.getOrNull(Users.deletedAt) != null,
        createdAt = row[AuditLogs.createdAt].toInstant(),
      )
    }
    byEntity
  }
}
