package alphainterplanetary.teven.data.event

import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.customer.CustomerResponse
import alphainterplanetary.teven.api.model.event.CreateEventRequest
import alphainterplanetary.teven.api.model.event.EventInventoryItem
import alphainterplanetary.teven.api.model.event.EventResponse
import alphainterplanetary.teven.api.model.event.RsvpStatus
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.core.Pagination
import alphainterplanetary.teven.data.customer.Customers
import alphainterplanetary.teven.data.dbQuery
import alphainterplanetary.teven.data.inventory.InventoryItems
import alphainterplanetary.teven.data.organization.Organizations
import alphainterplanetary.teven.data.user.Users
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.inSubQuery
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class EventStatusFilter {
  ACTIVE,
  DELETED,
  ALL,
}

class EventDao(private val clock: Clock = Clock.systemUTC()) {
  private fun activeCondition(): Op<Boolean> = Events.deletedAt.isNull()

  private fun statusCondition(status: EventStatusFilter): Op<Boolean>? = when (status) {
    EventStatusFilter.ACTIVE -> activeCondition()
    EventStatusFilter.DELETED -> Events.deletedAt.isNotNull()
    EventStatusFilter.ALL -> null
  }
  private suspend fun toEventResponse(row: ResultRow): EventResponse {
    val eventId = row[Events.id]

    val inventoryItems = EventInventory.selectAll().where { EventInventory.eventId eq eventId }
      .mapNotNull { eventInventoryRow ->
        InventoryItems.selectAll()
          .where { InventoryItems.id eq eventInventoryRow[EventInventory.inventoryItemId] }
          .singleOrNull()?.let { inventoryItemRow ->
            EventInventoryItem(
              inventoryId = eventInventoryRow[EventInventory.inventoryItemId],
              itemName = inventoryItemRow[InventoryItems.name],
              quantity = eventInventoryRow[EventInventory.quantity]
            )
          }
      }

    val rsvps = Rsvps.selectAll().where { Rsvps.eventId eq eventId }
      .mapNotNull { rsvpRow ->
        Users.selectAll().where { Users.id eq rsvpRow[Rsvps.userId] }
          .singleOrNull()?.let { userRow ->
            RsvpStatus(
              userId = rsvpRow[Rsvps.userId].value,
              displayName = userRow[Users.displayName],
              email = userRow[Users.email],
              availability = rsvpRow[Rsvps.availability],
              invitingUserId = rsvpRow[Rsvps.invitingUserId].value,
            )
          }
      }
      .filterNot { it.availability == "needs_action" && it.invitingUserId == it.userId }

    val organization = Organizations.selectAll()
      .where { Organizations.id eq row[Events.organizationId] }
      .single().let {
        OrganizationResponse(
          organizationId = it[Organizations.id].value,
          name = it[Organizations.name],
          contactInformation = it[Organizations.contactInformation],
          timezone = it[Organizations.timezone],
        )
      }

    val customer = row[Events.customerId]?.let { custId ->
      val customerRow = Customers.selectAll().where { Customers.id eq custId }.single()
      val customerOrgRow = Organizations.selectAll()
        .where { Organizations.id eq customerRow[Customers.organizationId] }
        .single()
      CustomerResponse(
        customerId = customerRow[Customers.id],
        name = customerRow[Customers.name],
        phone = customerRow[Customers.phone],
        address = customerRow[Customers.address],
        latitude = customerRow[Customers.latitude],
        longitude = customerRow[Customers.longitude],
        formattedAddress = customerRow[Customers.formattedAddress],
        notes = customerRow[Customers.notes],
        deletedAt = customerRow[Customers.deletedAt]?.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
        organization = OrganizationResponse(
          organizationId = customerOrgRow[Organizations.id].value,
          name = customerOrgRow[Organizations.name],
          contactInformation = customerOrgRow[Organizations.contactInformation],
          timezone = customerOrgRow[Organizations.timezone],
        )
      )
    }

    val instant = row[Events.startsAt].toInstant()
    val zone = row[Events.timezone]

    return EventResponse(
      eventId = eventId,
      title = row[Events.title],
      startsAt = instant.toString(),
      timezone = zone,
      durationMinutes = row[Events.durationMinutes],
      location = row[Events.location],
      latitude = row[Events.latitude],
      longitude = row[Events.longitude],
      formattedAddress = row[Events.formattedAddress],
      description = row[Events.description],
      inventoryItems = inventoryItems,
      customer = customer,
      rsvps = rsvps,
      organization = organization,
      openInvitation = row[Events.openInvitation],
      openVisibility = row[Events.openVisibility],
      numberOfStaffNeeded = row[Events.numberOfStaffNeeded],
      deletedAt = row[Events.deletedAt]?.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
    )
  }

  suspend fun createEvent(
    createEventRequest: CreateEventRequest,
    startsAt: Instant,
    timezone: String,
    actorUserId: Int,
  ): EventResponse = dbQuery {
    val id = Events.insert {
      it[title] = createEventRequest.title
      it[Events.startsAt] = OffsetDateTime.ofInstant(startsAt, ZoneOffset.UTC)
      it[Events.timezone] = timezone
      it[Events.durationMinutes] = createEventRequest.durationMinutes
      it[location] = createEventRequest.location
      it[latitude] = createEventRequest.latitude
      it[longitude] = createEventRequest.longitude
      it[formattedAddress] = createEventRequest.formattedAddress
      it[description] = createEventRequest.description
      it[customerId] = createEventRequest.customerId
      it[openInvitation] = createEventRequest.staffInvites.openInvitation
      it[openVisibility] = createEventRequest.openVisibility
      it[numberOfStaffNeeded] = createEventRequest.staffInvites.numberOfStaffNeeded
      it[organizationId] = createEventRequest.organizationId
    } get Events.id

    createEventRequest.inventoryItems.forEach { item ->
      EventInventory.insert {
        it[eventId] = id
        it[inventoryItemId] = item.inventoryId
        it[quantity] = item.quantity
      }
    }
    createEventRequest.staffInvites.specificStaffIds?.forEach { userId ->
      Rsvps.insert {
        it[eventId] = id
        it[Rsvps.userId] = userId
        it[availability] = "needs_action"
        it[invitingUserId] = actorUserId
      }
    }

    getEventByIdBare(id)!!
  }

  suspend fun getEvents(
    organizationId: Int?,
    customerId: Int? = null,
    inventoryId: Int? = null,
    startInstant: Instant?,
    endExclusiveInstant: Instant?,
    search: String?,
    limit: Int?,
    offset: Long?,
    sortBy: String?,
    sortOrder: String?,
    visibilityUserId: Int? = null,
    visibilityRestrictToOpenOrRsvp: Boolean = false,
    visibilityManagedOrganizationId: Int? = null,
    status: EventStatusFilter = EventStatusFilter.ACTIVE,
  ): PaginatedResponse<EventResponse> = dbQuery {
    val conditions = mutableListOf<Op<Boolean>>()
    statusCondition(status)?.let { conditions.add(it) }
    organizationId?.let { conditions.add(Events.organizationId eq it) }
    customerId?.let { conditions.add(Events.customerId eq it) }
    inventoryId?.let {
      conditions.add(
        Events.id inSubQuery EventInventory
          .select(EventInventory.eventId)
          .where { EventInventory.inventoryItemId eq it },
      )
    }
    startInstant?.let { conditions.add(Events.startsAt greaterEq OffsetDateTime.ofInstant(it, ZoneOffset.UTC)) }
    endExclusiveInstant?.let { conditions.add(Events.startsAt less OffsetDateTime.ofInstant(it, ZoneOffset.UTC)) }
    search?.let { conditions.add(Events.title.lowerCase() like "%${it.lowercase()}%") }
    if (visibilityRestrictToOpenOrRsvp) {
      val userId = requireNotNull(visibilityUserId) { "visibilityUserId required when visibility is restricted" }
      var visible: Op<Boolean> =
        (Events.openVisibility eq true) or
          (Events.openInvitation eq true) or
          (
            Events.id inSubQuery Rsvps
              .select(Rsvps.eventId)
              .where { Rsvps.userId eq userId }
            )
      visibilityManagedOrganizationId?.let { managedOrgId ->
        visible = visible or (Events.organizationId eq managedOrgId)
      }
      conditions.add(visible)
    }

    val baseQuery = Events innerJoin Organizations
    val query = if (conditions.isEmpty()) {
      baseQuery.selectAll()
    } else {
      val combinedCondition = conditions.reduce { acc, op -> acc and op }
      baseQuery.selectAll().where { combinedCondition }
    }

    val total = query.count()

    val sort = if (sortOrder == "desc") SortOrder.DESC else SortOrder.ASC
    when (sortBy) {
      "title" -> query.orderBy(Events.title, sort)
      "organization", "organizationName" -> query.orderBy(Organizations.name, sort)
      else -> query.orderBy(Events.startsAt, sort)
    }

    val effectiveOffset = offset ?: 0
    val bounded = startInstant != null || endExclusiveInstant != null
    val effectiveLimit = Pagination.effectiveLimit(
      requested = limit,
      max = if (bounded) Pagination.MAX_LIMIT_DATE_BOUNDED_EVENTS else Pagination.MAX_LIMIT,
    )
    query.offset(effectiveOffset)
    query.limit(effectiveLimit)

    val events = query.map { toEventResponse(it) }

    PaginatedResponse(
      items = events,
      total = total,
      offset = effectiveOffset,
      limit = effectiveLimit,
    )
  }

  private suspend fun getEventByIdBare(eventId: Int): EventResponse? = Events.selectAll().where { Events.id eq eventId }
    .mapNotNull { toEventResponse(it) }
    .singleOrNull()

  suspend fun getEventById(eventId: Int): EventResponse? = dbQuery {
    getEventByIdBare(eventId)
  }

  suspend fun updateEvent(
    eventId: Int,
    updateEventRequest: alphainterplanetary.teven.api.model.event.UpdateEventRequest,
    startsAt: Instant,
    timezone: String,
    actorUserId: Int,
  ): EventResponse? = dbQuery {
    val updated = Events.update({ Events.id eq eventId }) {
      it[Events.startsAt] = OffsetDateTime.ofInstant(startsAt, ZoneOffset.UTC)
      it[Events.timezone] = timezone
      updateEventRequest.title?.let { title -> it[Events.title] = title }
      updateEventRequest.durationMinutes?.let { minutes -> it[Events.durationMinutes] = minutes }
      updateEventRequest.location?.let { location -> it[Events.location] = location }
      updateEventRequest.latitude?.let { latitude -> it[Events.latitude] = latitude }
      updateEventRequest.longitude?.let { longitude -> it[Events.longitude] = longitude }
      updateEventRequest.formattedAddress?.let { formattedAddress ->
        it[Events.formattedAddress] = formattedAddress
      }
      updateEventRequest.description?.let { description -> it[Events.description] = description }
      updateEventRequest.customerId?.let { customerId -> it[Events.customerId] = customerId }
      updateEventRequest.openVisibility?.let { openVisibility -> it[Events.openVisibility] = openVisibility }
      updateEventRequest.organizationId?.let { organizationId ->
        it[Events.organizationId] =
          organizationId
      }

      updateEventRequest.inventoryItems?.let { inventoryItems ->
        EventInventory.deleteWhere { EventInventory.eventId eq eventId }
        inventoryItems.forEach { item ->
          EventInventory.insert { anEvInv ->
            anEvInv[EventInventory.eventId] = eventId
            anEvInv[inventoryItemId] = item.inventoryId
            anEvInv[quantity] = item.quantity
          }
        }
      }
      updateEventRequest.staffInvites?.let { staffInvites ->
        // Clear existing invited/awaiting-response RSVPs for this event to handle deselections.
        Rsvps.deleteWhere { (Rsvps.eventId eq eventId) and (Rsvps.availability eq "needs_action") }

        staffInvites.specificStaffIds?.let { specificStaffIds ->
          for (userId in specificStaffIds) {
            val existingRsvp =
              Rsvps.selectAll()
                .where { (Rsvps.eventId eq eventId) and (Rsvps.userId eq userId) }
                .singleOrNull()
            if (existingRsvp != null) {
              Rsvps.update({ (Rsvps.eventId eq eventId) and (Rsvps.userId eq userId) }) {
                it[Rsvps.availability] = "needs_action"
                it[Rsvps.invitingUserId] = actorUserId
              }
            } else {
              Rsvps.insert {
                it[Rsvps.eventId] = eventId
                it[Rsvps.userId] = userId
                it[Rsvps.availability] = "needs_action"
                it[Rsvps.invitingUserId] = actorUserId
              }
            }
          }
        }
        staffInvites.openInvitation.let { openInvitation ->
          it[Events.openInvitation] = openInvitation
        }
        staffInvites.numberOfStaffNeeded.let { numberOfStaffNeeded ->
          it[Events.numberOfStaffNeeded] = numberOfStaffNeeded
        }
      }
    } > 0
    if (!updated) return@dbQuery null
    getEventByIdBare(eventId)
  }

  suspend fun deleteEvent(eventId: Int): Boolean = dbQuery {
    Events.update({ (Events.id eq eventId) and Events.deletedAt.isNull() }) {
      it[deletedAt] = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
    } > 0
  }

  suspend fun restoreEvent(eventId: Int): Boolean = dbQuery {
    Events.update({ (Events.id eq eventId) and Events.deletedAt.isNotNull() }) {
      it[deletedAt] = null
    } > 0
  }

  suspend fun getInventoryConflicts(eventId: Int): List<alphainterplanetary.teven.api.model.event.EventConflictResponse> = dbQuery {
    val eventRow = Events.selectAll().where { Events.id eq eventId }.singleOrNull() ?: return@dbQuery emptyList()
    val eventStart = eventRow[Events.startsAt].toInstant()
    val eventEnd = eventStart.plus(java.time.Duration.ofMinutes(eventRow[Events.durationMinutes].toLong()))

    val allocations = (EventInventory innerJoin InventoryItems)
      .select(
        EventInventory.inventoryItemId,
        EventInventory.quantity,
        InventoryItems.name,
        InventoryItems.quantity,
      )
      .where { EventInventory.eventId eq eventId }
      .toList()

    allocations.mapNotNull { allocation ->
      val inventoryId = allocation[EventInventory.inventoryItemId]
      val requestedQty = allocation[EventInventory.quantity]
      val itemName = allocation[InventoryItems.name]
      val availableQty = allocation[InventoryItems.quantity]

      val overlapping = (EventInventory innerJoin Events)
        .select(EventInventory.eventId, EventInventory.quantity, Events.startsAt, Events.durationMinutes)
        .where {
          (EventInventory.inventoryItemId eq inventoryId) and
            (EventInventory.eventId neq eventId) and
            Events.deletedAt.isNull()
        }
        .mapNotNull { row ->
          val otherStart = row[Events.startsAt].toInstant()
          val otherEnd = otherStart.plus(java.time.Duration.ofMinutes(row[Events.durationMinutes].toLong()))
          val overlaps = eventStart.isBefore(otherEnd) && otherStart.isBefore(eventEnd)
          if (overlaps) {
            row[EventInventory.eventId] to row[EventInventory.quantity]
          } else {
            null
          }
        }

      val otherCommitted = overlapping.sumOf { it.second }
      val committed = otherCommitted + requestedQty
      if (committed > availableQty) {
        alphainterplanetary.teven.api.model.event.EventConflictResponse(
          type = "INVENTORY_OVERBOOKED",
          inventoryId = inventoryId,
          inventoryName = itemName,
          quantityRequested = requestedQty,
          quantityAvailable = availableQty,
          quantityCommitted = committed,
          overlappingEventIds = overlapping.map { it.first }.distinct().sorted(),
          message = "Inventory \"$itemName\" is overbooked: needs $committed across overlapping events but only $availableQty available.",
        )
      } else {
        null
      }
    }
  }

  suspend fun rsvpToEvent(eventId: Int, userId: Int, availability: String): EventResponse? = dbQuery {
    val existingRsvp =
      Rsvps.selectAll().where { (Rsvps.eventId eq eventId) and (Rsvps.userId eq userId) }.singleOrNull()
    val changed = if (existingRsvp != null) {
      // User already RSVP'd; preserve invitingUserId (only roster edits change it).
      Rsvps.update({ (Rsvps.eventId eq eventId) and (Rsvps.userId eq userId) }) {
        it[Rsvps.availability] = availability
      } > 0
    } else {
      // No existing RSVP, insert a new one (self-invited/joined).
      Rsvps.insert {
        it[Rsvps.eventId] = eventId
        it[Rsvps.userId] = userId
        it[Rsvps.availability] = availability
        it[Rsvps.invitingUserId] = userId
      }.resultedValues?.isNotEmpty() ?: false
    }
    if (!changed) return@dbQuery null
    getEventByIdBare(eventId)
  }

  suspend fun getEventsForInventoryItem(inventoryItemId: Int): List<EventResponse> = dbQuery {
    (EventInventory innerJoin Events)
      .select(Events.columns)
      .where { (EventInventory.inventoryItemId eq inventoryItemId) and Events.deletedAt.isNull() }
      .map { toEventResponse(it) }
  }

  suspend fun getRequestedRsvpEventsForUser(userId: Int): List<EventResponse> = dbQuery {
    val eventIds = (Rsvps innerJoin Events)
      .select(Rsvps.eventId)
      .where {
        (Rsvps.userId eq userId) and
          (Rsvps.availability eq "needs_action") and
          (Rsvps.invitingUserId neq Rsvps.userId) and
          Events.deletedAt.isNull()
      }
      .map { it[Rsvps.eventId] }

    eventIds.mapNotNull { eventId ->
      getEventById(eventId)
    }
  }

  suspend fun getRsvpOverlaps(userId: Int, eventId: Int): List<alphainterplanetary.teven.api.model.event.EventConflictResponse> = dbQuery {
    val eventRow = Events.selectAll().where { Events.id eq eventId }.singleOrNull() ?: return@dbQuery emptyList()
    val eventStart = eventRow[Events.startsAt].toInstant()
    val eventEnd = eventStart.plus(java.time.Duration.ofMinutes(eventRow[Events.durationMinutes].toLong()))

    val overlapping = (Rsvps innerJoin Events)
      .select(Rsvps.eventId, Rsvps.availability, Events.title, Events.startsAt, Events.durationMinutes)
      .where {
        (Rsvps.userId eq userId) and
          (Rsvps.eventId neq eventId) and
          (Rsvps.availability inList listOf("accepted", "tentative")) and
          Events.deletedAt.isNull()
      }
      .mapNotNull { row ->
        val otherStart = row[Events.startsAt].toInstant()
        val otherEnd = otherStart.plus(java.time.Duration.ofMinutes(row[Events.durationMinutes].toLong()))
        val overlaps = eventStart.isBefore(otherEnd) && otherStart.isBefore(eventEnd)
        if (!overlaps) return@mapNotNull null
        val otherId = row[Rsvps.eventId]
        val otherTitle = row[Events.title]
        val otherAvailability = row[Rsvps.availability]
        alphainterplanetary.teven.api.model.event.EventConflictResponse(
          type = "RSVP_OVERLAP",
          overlappingEventIds = listOf(otherId),
          message = "Overlaps with \"$otherTitle\" (you are $otherAvailability).",
        )
      }

    overlapping
  }
}
