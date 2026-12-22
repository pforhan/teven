package alphainterplanetary.teven.data.inventory

import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.event.EventSummaryResponse
import alphainterplanetary.teven.api.model.inventory.CreateInventoryItemRequest
import alphainterplanetary.teven.api.model.inventory.InventoryItemResponse
import alphainterplanetary.teven.api.model.inventory.TrackInventoryUsageRequest
import alphainterplanetary.teven.api.model.inventory.UpdateInventoryItemRequest
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.core.Pagination
import alphainterplanetary.teven.data.dbQuery
import alphainterplanetary.teven.data.event.EventInventory
import alphainterplanetary.teven.data.event.Events
import alphainterplanetary.teven.data.organization.Organizations
import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.jetbrains.exposed.v1.core.Count
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

enum class InventoryStatusFilter {
  ACTIVE,
  DEACTIVATED,
  ALL,
}

class InventoryDao(private val clock: Clock) {
  private fun activeCondition(): Op<Boolean> = InventoryItems.deletedAt.isNull()

  private fun toOrganizationResponse(row: ResultRow): OrganizationResponse =
    OrganizationResponse(
      organizationId = row[Organizations.id].value,
      name = row[Organizations.name],
      contactInformation = row[Organizations.contactInformation],
      timezone = row[Organizations.timezone],
    )

  private fun eventsFor(inventoryId: Int): List<EventSummaryResponse> =
    (EventInventory innerJoin Events)
      .select(EventInventory.eventId, EventInventory.quantity)
      .where { (EventInventory.inventoryItemId eq inventoryId) and Events.deletedAt.isNull() }
      .map { EventSummaryResponse(it[EventInventory.eventId], "", it[EventInventory.quantity]) }

  private fun toInventoryItemDetailResponse(row: ResultRow): InventoryItemResponse {
    val inventoryId = row[InventoryItems.id].value
    val events = eventsFor(inventoryId)
    val organization = Organizations.selectAll()
      .where { Organizations.id eq row[InventoryItems.organizationId] }
      .single()
      .let(::toOrganizationResponse)

    return InventoryItemResponse(
      inventoryId = inventoryId,
      name = row[InventoryItems.name],
      description = row[InventoryItems.description],
      quantity = row[InventoryItems.quantity],
      eventCount = events.size,
      events = events,
      deletedAt = row[InventoryItems.deletedAt]?.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
      organization = organization,
    )
  }

  private fun toInventoryItemListResponse(
    row: ResultRow,
    eventCount: Int,
  ): InventoryItemResponse {
    val organization = Organizations.selectAll()
      .where { Organizations.id eq row[InventoryItems.organizationId] }
      .single()
      .let(::toOrganizationResponse)

    return InventoryItemResponse(
      inventoryId = row[InventoryItems.id].value,
      name = row[InventoryItems.name],
      description = row[InventoryItems.description],
      quantity = row[InventoryItems.quantity],
      eventCount = eventCount,
      events = emptyList(),
      deletedAt = row[InventoryItems.deletedAt]?.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
      organization = organization,
    )
  }

  suspend fun getInventoryItems(
    organizationId: Int?,
    search: String?,
    limit: Int?,
    offset: Long?,
    sortBy: String?,
    sortOrder: String?,
    status: InventoryStatusFilter = InventoryStatusFilter.ACTIVE,
  ): PaginatedResponse<InventoryItemResponse> = dbQuery {
    val conditions = mutableListOf<Op<Boolean>>()
    when (status) {
      InventoryStatusFilter.ACTIVE -> conditions.add(activeCondition())
      InventoryStatusFilter.DEACTIVATED -> conditions.add(InventoryItems.deletedAt.isNotNull())
      InventoryStatusFilter.ALL -> {}
    }
    organizationId?.let { conditions.add(InventoryItems.organizationId eq it) }
    search?.let { conditions.add(InventoryItems.name.lowerCase() like "%${it.lowercase()}%") }

    val baseQuery = InventoryItems innerJoin Organizations
    val query = if (conditions.isEmpty()) {
      baseQuery.selectAll()
    } else {
      val combinedCondition = conditions.reduce { acc, op -> acc and op }
      baseQuery.selectAll().where { combinedCondition }
    }

    val total = query.count()

    val sort = if (sortOrder == "desc") SortOrder.DESC else SortOrder.ASC
    when (sortBy) {
      "name" -> query.orderBy(InventoryItems.name, sort)
      "quantity" -> query.orderBy(InventoryItems.quantity, sort)
      "organization", "organizationName" -> query.orderBy(Organizations.name, sort)
      else -> query.orderBy(InventoryItems.id, sort)
    }

    val effectiveOffset = offset ?: 0
    val effectiveLimit = Pagination.effectiveLimit(limit)
    query.offset(effectiveOffset)
    query.limit(effectiveLimit)

    val rows = query.toList()
    val ids = rows.map { it[InventoryItems.id].value }
    val eventCounts = if (ids.isEmpty()) {
      emptyMap()
    } else {
      val countExpr = Count(EventInventory.eventId)
      (EventInventory innerJoin Events)
        .select(EventInventory.inventoryItemId, countExpr)
        .where { (EventInventory.inventoryItemId inList ids) and Events.deletedAt.isNull() }
        .groupBy(EventInventory.inventoryItemId)
        .associate { it[EventInventory.inventoryItemId] to it[countExpr].toInt() }
    }

    val items = rows.map { row ->
      val id = row[InventoryItems.id].value
      toInventoryItemListResponse(row, eventCounts[id] ?: 0)
    }

    PaginatedResponse(
      items = items,
      total = total,
      offset = effectiveOffset,
      limit = effectiveLimit,
    )
  }

  suspend fun getAllInventoryItems(includeDeactivated: Boolean = false): List<InventoryItemResponse> = dbQuery {
    val query = if (includeDeactivated) {
      InventoryItems.selectAll()
    } else {
      InventoryItems.selectAll().where { activeCondition() }
    }
    query.map { toInventoryItemDetailResponse(it) }
  }

  suspend fun getAllInventoryItemsByOrganization(
    organizationId: Int,
    includeDeactivated: Boolean = false,
  ): List<InventoryItemResponse> =
    dbQuery {
      val condition = if (includeDeactivated) {
        InventoryItems.organizationId eq organizationId
      } else {
        (InventoryItems.organizationId eq organizationId) and activeCondition()
      }
      InventoryItems.selectAll()
        .where { condition }
        .map { toInventoryItemDetailResponse(it) }
    }

  suspend fun getInventoryItemById(
    inventoryId: Int,
    includeDeactivated: Boolean = false,
  ): InventoryItemResponse? = dbQuery {
    val condition = if (includeDeactivated) {
      InventoryItems.id eq inventoryId
    } else {
      (InventoryItems.id eq inventoryId) and activeCondition()
    }
    InventoryItems.selectAll()
      .where { condition }
      .mapNotNull { toInventoryItemDetailResponse(it) }
      .singleOrNull()
  }

  suspend fun createInventoryItem(createInventoryItemRequest: CreateInventoryItemRequest): InventoryItemResponse =
    dbQuery {
      val id = InventoryItems.insert { insertStatement ->
        insertStatement[name] = createInventoryItemRequest.name
        insertStatement[description] = createInventoryItemRequest.description
        insertStatement[quantity] = createInventoryItemRequest.quantity
        insertStatement[organizationId] = createInventoryItemRequest.organizationId!!
      } get InventoryItems.id

      InventoryItemResponse(
        inventoryId = id.value,
        name = createInventoryItemRequest.name,
        description = createInventoryItemRequest.description,
        quantity = createInventoryItemRequest.quantity,
        eventCount = 0,
        events = emptyList(),
        deletedAt = null,
        organization = Organizations.selectAll()
          .where { Organizations.id eq createInventoryItemRequest.organizationId }
          .single()
          .let(::toOrganizationResponse),
      )
    }

  suspend fun updateInventoryItem(
    inventoryId: Int,
    updateInventoryItemRequest: UpdateInventoryItemRequest,
  ): InventoryItemResponse? = dbQuery {
    val updated = InventoryItems.update(
      { (InventoryItems.id eq inventoryId) and InventoryItems.deletedAt.isNull() },
    ) {
      updateInventoryItemRequest.name?.let { name -> it[InventoryItems.name] = name }
      updateInventoryItemRequest.description?.let { description ->
        it[InventoryItems.description] = description
      }
      updateInventoryItemRequest.quantity?.let { quantity ->
        it[InventoryItems.quantity] = quantity
      }
      updateInventoryItemRequest.organizationId?.let { organizationId ->
        it[InventoryItems.organizationId] = organizationId
      }
    } > 0
    if (!updated) return@dbQuery null

    InventoryItems.selectAll()
      .where { InventoryItems.id eq inventoryId }
      .mapNotNull { toInventoryItemDetailResponse(it) }
      .singleOrNull()
  }

  suspend fun deactivateInventoryItem(inventoryId: Int): Boolean = dbQuery {
    InventoryItems.update({ (InventoryItems.id eq inventoryId) and InventoryItems.deletedAt.isNull() }) {
      it[deletedAt] = OffsetDateTime.now()
    } > 0
  }

  suspend fun restoreInventoryItem(inventoryId: Int): Boolean = dbQuery {
    InventoryItems.update({ (InventoryItems.id eq inventoryId) and InventoryItems.deletedAt.isNotNull() }) {
      it[deletedAt] = null
    } > 0
  }

  suspend fun deleteInventoryItem(inventoryId: Int): Boolean = deactivateInventoryItem(inventoryId)

  suspend fun trackInventoryUsage(
    inventoryId: Int,
    trackInventoryUsageRequest: TrackInventoryUsageRequest,
  ): InventoryItemResponse? = dbQuery {
    // 7.24: usage_date is the event's date in the event's own zone (not the
    // server's wall clock). The event carries its zone; a PK lookup is enough.
    val event =
      Events.selectAll()
        .where { Events.id eq trackInventoryUsageRequest.eventId }
        .single()
    val usageDate =
      event[Events.startsAt].toInstant().atZone(ZoneId.of(event[Events.timezone])).toLocalDate()

    InventoryUsage.insert {
      it[InventoryUsage.inventoryId] = inventoryId
      it[InventoryUsage.eventId] = trackInventoryUsageRequest.eventId
      it[InventoryUsage.quantityUsed] = trackInventoryUsageRequest.quantity
      it[InventoryUsage.usageDate] = usageDate
    }

    val condition = InventoryItems.id eq inventoryId
    InventoryItems.selectAll()
      .where { condition }
      .mapNotNull { toInventoryItemDetailResponse(it) }
      .singleOrNull()
  }

  suspend fun getInventoryItemsForEvent(eventId: Int): List<InventoryItemResponse> = dbQuery {
    (EventInventory innerJoin InventoryItems)
      .select(InventoryItems.columns)
      .where { EventInventory.eventId eq eventId }
      .map { toInventoryItemDetailResponse(it) }
  }
}
