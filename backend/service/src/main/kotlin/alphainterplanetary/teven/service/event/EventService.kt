package alphainterplanetary.teven.service.event

import alphainterplanetary.teven.api.model.event.CreateEventRequest
import alphainterplanetary.teven.api.model.event.EventConflictResponse
import alphainterplanetary.teven.api.model.event.EventResponse
import alphainterplanetary.teven.api.model.event.UpdateEventRequest
import alphainterplanetary.teven.core.BadRequestException
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.event.EventDao
import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
import alphainterplanetary.teven.data.customer.CustomerDao
import alphainterplanetary.teven.data.event.EventStatusFilter
import alphainterplanetary.teven.data.inventory.InventoryDao
import alphainterplanetary.teven.data.user.UserDao
import alphainterplanetary.teven.service.audit.AuditService
import alphainterplanetary.teven.service.organization.OrganizationService
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

class EventService(
  private val eventDao: EventDao,
  private val organizationService: OrganizationService,
  private val customerDao: CustomerDao,
  private val inventoryDao: InventoryDao,
  private val userDao: UserDao,
  private val auditService: AuditService,
) {
  suspend fun createEvent(
    authContext: AuthContext,
    createEventRequest: CreateEventRequest,
  ): EventResponse {
    if (createEventRequest.title.isBlank()) {
      throw IllegalArgumentException("Event title cannot be empty")
    }

    val organizationIdToUse = if (authContext.hasPermission(Permission.MANAGE_EVENTS_GLOBAL)) {
      createEventRequest.organizationId
    } else {
      authContext.organizationId
    }

    val requestWithOrgId = createEventRequest.copy(organizationId = organizationIdToUse)

    validateCustomerReference(requestWithOrgId.customerId, organizationIdToUse)
    validateInventoryReferences(requestWithOrgId.inventoryItems.map { it.inventoryId }, organizationIdToUse)
    validateStaffReferences(requestWithOrgId.staffInvites.specificStaffIds, organizationIdToUse)

    val timezone = resolveZone(requestWithOrgId.timezone)
    val startsAt =
        parseInstant(requestWithOrgId.startsAt) ?: throw BadRequestException("Invalid event startsAt")

    val created = eventDao.createEvent(requestWithOrgId, startsAt, timezone, authContext.userId)
    auditService.record(
      authContext = authContext,
      organizationId = created.organization.organizationId,
      entityType = AuditEntityType.EVENT,
      entityId = created.eventId,
      action = AuditAction.CREATE,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Created event"))
        put("title", JsonPrimitive(created.title))
      },
    )
    return created
  }

  suspend fun getEvents(
    authContext: AuthContext,
    startDate: String?,
    endDate: String?,
    search: String?,
    limit: Int?,
    offset: Long?,
    sortBy: String?,
    sortOrder: String?,
    organizationId: Int?,
    timezone: String?,
    customerId: Int? = null,
    inventoryId: Int? = null,
    status: String? = null,
  ): PaginatedResponse<EventResponse> {
    val requestedStatus = parseStatus(status)
    val canManageAll = authContext.hasPermission(Permission.MANAGE_EVENTS_GLOBAL)
    val canManageOrg = authContext.hasPermission(Permission.MANAGE_EVENTS_ORGANIZATION)
    val canManageAny = canManageAll || canManageOrg
    if (requestedStatus != EventStatusFilter.ACTIVE && !canManageAny) {
      throw IllegalAccessException("User not authorized to view deleted events")
    }

    val organizationIdToUse = if (authContext.hasPermission(Permission.VIEW_EVENTS_GLOBAL)) {
      organizationId
    } else {
      authContext.organizationId
    }
    if (requestedStatus != EventStatusFilter.ACTIVE && !canManageAll) {
      // Org-scoped managers only see trash for their own org.
      if (organizationIdToUse != authContext.organizationId) {
        throw IllegalAccessException("User not authorized to view deleted events for other organizations")
      }
    }

    validateCustomerFilter(authContext, customerId, organizationIdToUse)
    validateInventoryFilter(authContext, inventoryId, organizationIdToUse)

    val zone = resolveZone(timezone ?: defaultZone(organizationIdToUse ?: authContext.organizationId, authContext))
    val startInstant =
        startDate?.let { LocalDate.parse(it).atStartOfDay(ZoneId.of(zone)).toInstant() }
    val endExclusiveInstant =
        endDate?.let { LocalDate.parse(it).plusDays(1).atStartOfDay(ZoneId.of(zone)).toInstant() }

    val restrictToOpenOrRsvp = !canManageAll

    val result = eventDao.getEvents(
      organizationId = organizationIdToUse,
      customerId = customerId,
      inventoryId = inventoryId,
      startInstant = startInstant,
      endExclusiveInstant = endExclusiveInstant,
      search = search,
      limit = limit,
      offset = offset,
      sortBy = sortBy,
      sortOrder = sortOrder,
      visibilityUserId = authContext.userId,
      visibilityRestrictToOpenOrRsvp = restrictToOpenOrRsvp,
      visibilityManagedOrganizationId = if (canManageOrg) authContext.organizationId else null,
      status = requestedStatus,
    )
    return enrichDeletedBy(result)
  }

  suspend fun getEventById(authContext: AuthContext, eventId: Int): EventResponse? {
    val event = eventDao.getEventById(eventId) ?: return null
    if (event.deletedAt != null) {
      return if (canManageEvent(authContext, event)) enrichDeletedBy(event) else null
    }
    return if (canViewEvent(authContext, event)) enrichConflicts(event) else null
  }

  suspend fun updateEvent(
    authContext: AuthContext,
    eventId: Int,
    updateEventRequest: UpdateEventRequest,
  ): EventResponse? {
    val event = eventDao.getEventById(eventId)
      ?: return null // Event not found

    if (event.deletedAt != null) {
      throw BadRequestException("Event has been deleted")
    }

    if (!authContext.hasPermission(Permission.MANAGE_EVENTS_GLOBAL) && event.organization.organizationId != authContext.organizationId) {
      throw IllegalAccessException("User not authorized to update events outside their organization")
    }

    val requestWithOrgId =
        if (authContext.hasPermission(Permission.MANAGE_EVENTS_GLOBAL)) {
          updateEventRequest
        } else {
          if (updateEventRequest.organizationId != null && updateEventRequest.organizationId != event.organization.organizationId) {
            throw IllegalArgumentException("Non-MANAGE_EVENTS_GLOBAL users cannot change event organizationId")
          }
          updateEventRequest.copy(organizationId = event.organization.organizationId)
        }

    val targetOrgId = requestWithOrgId.organizationId ?: event.organization.organizationId

    val requestedCustomerId = updateEventRequest.customerId
    if (requestedCustomerId != null) {
      validateCustomerReference(requestedCustomerId, targetOrgId)
    } else if (targetOrgId != event.organization.organizationId) {
      event.customer?.let { validateCustomerReference(it.customerId, targetOrgId) }
    }

    val requestedInventoryItems = updateEventRequest.inventoryItems
    if (requestedInventoryItems != null) {
      validateInventoryReferences(requestedInventoryItems.map { it.inventoryId }, targetOrgId)
    } else if (targetOrgId != event.organization.organizationId) {
      validateInventoryReferences(event.inventoryItems.map { it.inventoryId }, targetOrgId)
    }

    val requestedStaffIds = updateEventRequest.staffInvites?.specificStaffIds
    if (requestedStaffIds != null) {
      validateStaffReferences(requestedStaffIds, targetOrgId)
    } else if (targetOrgId != event.organization.organizationId) {
      val invitedUserIds = event.rsvps.map { it.userId }
      validateStaffReferences(invitedUserIds, targetOrgId)
    }

    val updateStartsAt = updateEventRequest.startsAt
    val updateTimezone = updateEventRequest.timezone
    val (startsAt, timezone) =
        when {
          updateStartsAt != null && updateTimezone != null -> {
            val resolvedZone = resolveZone(updateTimezone)
            val instant =
                parseInstant(updateStartsAt) ?: throw BadRequestException("Invalid event startsAt")
            instant to resolvedZone
          }
          updateStartsAt == null && updateTimezone == null -> {
            Instant.parse(event.startsAt) to event.timezone
          }
          else -> throw BadRequestException("Event startsAt and timezone must be sent together")
        }

    val updated = eventDao.updateEvent(eventId, requestWithOrgId, startsAt, timezone, authContext.userId)
    if (updated != null) {
      val changes = eventChanges(before = event, after = updated)
      if (changes.isNotEmpty()) {
        auditService.record(
          authContext = authContext,
          organizationId = updated.organization.organizationId,
          entityType = AuditEntityType.EVENT,
          entityId = eventId,
          action = AuditAction.UPDATE,
          details = buildJsonObject {
            put("version", JsonPrimitive(1))
            put("summary", JsonPrimitive("Updated event"))
            put("changes", JsonObject(changes))
          },
        )
      }
    }
    return updated
  }

  suspend fun deleteEvent(authContext: AuthContext, eventId: Int): Boolean {
    val event = eventDao.getEventById(eventId) ?: return false

    if (!authContext.hasPermission(Permission.MANAGE_EVENTS_GLOBAL) && event.organization.organizationId != authContext.organizationId) {
      throw IllegalAccessException("User not authorized to delete events outside their organization")
    }
    if (event.deletedAt != null) return true
    val deleted = eventDao.deleteEvent(eventId)
    if (deleted) {
      auditService.record(
        authContext = authContext,
        organizationId = event.organization.organizationId,
        entityType = AuditEntityType.EVENT,
        entityId = eventId,
        action = AuditAction.DELETE,
      )
    }
    return deleted
  }

  suspend fun restoreEvent(authContext: AuthContext, eventId: Int): EventResponse? {
    val event = eventDao.getEventById(eventId) ?: return null

    if (!authContext.hasPermission(Permission.MANAGE_EVENTS_GLOBAL) && event.organization.organizationId != authContext.organizationId) {
      throw IllegalAccessException("User not authorized to restore events outside their organization")
    }
    if (event.deletedAt == null) return enrichConflicts(enrichDeletedBy(event))
    val restored = eventDao.restoreEvent(eventId)
    if (!restored) return enrichConflicts(enrichDeletedBy(eventDao.getEventById(eventId) ?: return null))
    auditService.record(
      authContext = authContext,
      organizationId = event.organization.organizationId,
      entityType = AuditEntityType.EVENT,
      entityId = eventId,
      action = AuditAction.RESTORE,
    )
    return eventDao.getEventById(eventId)?.let { enrichConflicts(enrichDeletedBy(it)) }
  }

  suspend fun rsvpToEvent(
    authContext: AuthContext,
    eventId: Int,
    userId: Int,
    availability: String,
  ): EventResponse {
    val event = eventDao.getEventById(eventId)
      ?: throw NoSuchElementException("Event not found")

    if (event.deletedAt != null) {
      throw BadRequestException("Event has been deleted")
    }

    if (!canViewEvent(authContext, event)) {
      throw NoSuchElementException("Event not found")
    }

    if (event.organization.organizationId != authContext.organizationId) {
      throw NoSuchElementException("Event not found")
    }

    if (!authContext.hasPermission(Permission.ASSIGN_TO_EVENTS_SELF)) {
      throw IllegalAccessException("User not authorized to RSVP to this event")
    }

    val canJoin = event.openInvitation || hasRsvpRow(authContext, event) || canManageEvent(authContext, event)
    if (!canJoin) {
      throw IllegalAccessException("User not authorized to RSVP to this event")
    }

    val eventStart = Instant.parse(event.startsAt)
    if (Instant.now().isAfter(eventStart + RSVP_PAST_EVENT_GRACE_PERIOD)) {
      throw BadRequestException("This event is too far in the past to RSVP")
    }

    val normalizedAvailability = when (availability) {
      "accepted", "declined", "tentative", "needs_action" -> availability
      else -> throw BadRequestException("Invalid RSVP availability: $availability")
    }

    return eventDao.rsvpToEvent(eventId, userId, normalizedAvailability)
      ?: throw NoSuchElementException("Event not found")
  }

  suspend fun getRequestedRsvpEventsForUser(authContext: AuthContext): List<EventResponse> {
    return eventDao.getRequestedRsvpEventsForUser(authContext.userId)
      .filter { canViewEvent(authContext, it) }
  }

  suspend fun getRsvpOverlaps(authContext: AuthContext, eventId: Int): List<EventConflictResponse> {
    val event = eventDao.getEventById(eventId) ?: throw NoSuchElementException("Event not found")
    if (event.deletedAt != null) throw BadRequestException("Event has been deleted")
    if (!canViewEvent(authContext, event)) throw NoSuchElementException("Event not found")
    return eventDao.getRsvpOverlaps(authContext.userId, eventId)
  }

  private fun canManageEvent(authContext: AuthContext, event: EventResponse): Boolean =
    authContext.hasPermission(Permission.MANAGE_EVENTS_GLOBAL) ||
      (
        authContext.hasPermission(Permission.MANAGE_EVENTS_ORGANIZATION) &&
          event.organization.organizationId == authContext.organizationId
        )

  private fun isEffectivelyOpen(event: EventResponse): Boolean =
    event.openVisibility || event.openInvitation

  private fun hasRsvpRow(authContext: AuthContext, event: EventResponse): Boolean =
    event.rsvps.any { it.userId == authContext.userId }

  private fun canViewEvent(authContext: AuthContext, event: EventResponse): Boolean {
    if (canManageEvent(authContext, event)) return true

    val sameOrg = event.organization.organizationId == authContext.organizationId
    val hasGlobalView = authContext.hasPermission(Permission.VIEW_EVENTS_GLOBAL)
    val hasOrgView = authContext.hasPermission(Permission.VIEW_EVENTS_ORGANIZATION)

    if (!hasGlobalView && !(hasOrgView && sameOrg)) return false

    if (isEffectivelyOpen(event)) return true

    return hasRsvpRow(authContext, event)
  }



  private fun parseStatus(status: String?): EventStatusFilter = when (status?.lowercase()) {
    null, "", "active" -> EventStatusFilter.ACTIVE
    "deleted" -> EventStatusFilter.DELETED
    "all" -> EventStatusFilter.ALL
    else -> throw BadRequestException("Invalid status filter: $status")
  }

  private suspend fun enrichConflicts(event: EventResponse): EventResponse {
    val conflicts = eventDao.getInventoryConflicts(event.eventId)
    return if (conflicts.isEmpty()) event else event.copy(conflicts = conflicts)
  }

  private suspend fun enrichDeletedBy(event: EventResponse): EventResponse {
    if (event.deletedAt == null) return event
    val actor = auditService.getLatestActorsForEntities(
      entityType = AuditEntityType.EVENT,
      entityIds = listOf(event.eventId),
      action = AuditAction.DELETE,
    )[event.eventId] ?: return event
    return event.copy(
      deletedByDisplayName = formatActorName(actor.actorDisplayName, actor.actorUsername, actor.actorDeleted),
    )
  }

  private suspend fun enrichDeletedBy(
    result: PaginatedResponse<EventResponse>,
  ): PaginatedResponse<EventResponse> {
    val deletedIds = result.items.filter { it.deletedAt != null }.map { it.eventId }
    if (deletedIds.isEmpty()) return result
    val actors = auditService.getLatestActorsForEntities(
      entityType = AuditEntityType.EVENT,
      entityIds = deletedIds,
      action = AuditAction.DELETE,
    )
    return result.copy(
      items = result.items.map { event ->
        val actor = actors[event.eventId] ?: return@map event
        event.copy(deletedByDisplayName = formatActorName(actor.actorDisplayName, actor.actorUsername, actor.actorDeleted))
      },
    )
  }

  private fun formatActorName(displayName: String?, username: String?, deleted: Boolean): String {
    val base = displayName?.takeIf { it.isNotBlank() }
      ?: username?.takeIf { it.isNotBlank() }
      ?: "Unknown"
    return if (deleted) "$base (deleted)" else base
  }

  private suspend fun validateCustomerFilter(
    authContext: AuthContext,
    customerId: Int?,
    organizationIdToUse: Int?,
  ) {
    if (customerId == null) return
    val customer = customerDao.getCustomerById(customerId, includeDeactivated = true)
      ?: throw BadRequestException("Invalid customer filter")
    val sameOrg = customer.organization.organizationId == authContext.organizationId
    val canAccessAnyOrg = authContext.hasPermission(Permission.VIEW_EVENTS_GLOBAL)
    if (!canAccessAnyOrg && !sameOrg) {
      throw BadRequestException("Invalid customer filter")
    }
    if (organizationIdToUse != null && customer.organization.organizationId != organizationIdToUse) {
      throw BadRequestException("Invalid customer filter")
    }
  }

  private suspend fun validateInventoryFilter(
    authContext: AuthContext,
    inventoryId: Int?,
    organizationIdToUse: Int?,
  ) {
    if (inventoryId == null) return
    val item = inventoryDao.getInventoryItemById(inventoryId)
      ?: throw BadRequestException("Invalid inventory filter")
    val sameOrg = item.organization.organizationId == authContext.organizationId
    val canAccessAnyOrg = authContext.hasPermission(Permission.VIEW_EVENTS_GLOBAL)
    if (!canAccessAnyOrg && !sameOrg) {
      throw BadRequestException("Invalid inventory filter")
    }
    if (organizationIdToUse != null && item.organization.organizationId != organizationIdToUse) {
      throw BadRequestException("Invalid inventory filter")
    }
  }

  private suspend fun validateCustomerReference(customerId: Int?, organizationId: Int) {
    if (customerId == null) return
    val customer = customerDao.getCustomerById(customerId, includeDeactivated = false)
      ?: throw BadRequestException("Invalid customer reference")
    if (customer.organization.organizationId != organizationId) {
      throw BadRequestException("Invalid customer reference")
    }
  }

  private suspend fun validateInventoryReferences(inventoryIds: List<Int>, organizationId: Int) {
    if (inventoryIds.isEmpty()) return
    val seen = mutableSetOf<Int>()
    for (inventoryId in inventoryIds) {
      if (!seen.add(inventoryId)) continue
      val item = inventoryDao.getInventoryItemById(inventoryId)
        ?: throw BadRequestException("Invalid inventory reference")
      if (item.organization.organizationId != organizationId) {
        throw BadRequestException("Invalid inventory reference")
      }
    }
  }

  private suspend fun validateStaffReferences(userIds: List<Int>?, organizationId: Int) {
    val ids = userIds ?: return
    if (ids.isEmpty()) return
    val orgUsers = userDao.getUsersByOrganization(organizationId, includeDeactivated = false)
    val orgUserIds = orgUsers.map { it.userId }.toSet()
    val invalid = ids.filterNot { it in orgUserIds }
    if (invalid.isNotEmpty()) {
      throw BadRequestException("Invalid staff reference")
    }
  }

  private fun resolveZone(timezone: String?): String {
    val zone = timezone ?: DEFAULT_TIME_ZONE
    if (!ZoneId.getAvailableZoneIds().contains(zone)) {
      throw BadRequestException("Unknown time zone: $zone")
    }
    return zone
  }

  private suspend fun defaultZone(organizationId: Int, authContext: AuthContext): String {
    val organization = organizationService.getOrganizationZone(organizationId)
    return organization ?: DEFAULT_TIME_ZONE
  }

  private fun parseInstant(raw: String): Instant? {
    return try {
      OffsetDateTime.parse(raw).toInstant()
    } catch (e: DateTimeParseException) {
      null
    }
  }

  private fun eventChanges(before: EventResponse, after: EventResponse): Map<String, JsonObject> {
    val changes = linkedMapOf<String, JsonObject>()

    fun scalar(name: String, old: Any?, new: Any?) {
      if (old != new) {
        changes[name] = buildJsonObject {
          put("from", jsonValue(old))
          put("to", jsonValue(new))
        }
      }
    }

    fun ref(name: String, oldId: Int?, oldName: String?, newId: Int?, newName: String?) {
      if (oldId != newId) {
        changes[name] = buildJsonObject {
          put(
            "from",
            if (oldId == null) JsonNull else buildJsonObject {
              put("id", JsonPrimitive(oldId))
              if (oldName != null) put("name", JsonPrimitive(oldName))
            },
          )
          put(
            "to",
            if (newId == null) JsonNull else buildJsonObject {
              put("id", JsonPrimitive(newId))
              if (newName != null) put("name", JsonPrimitive(newName))
            },
          )
        }
      }
    }

    scalar("title", before.title, after.title)
    scalar("startsAt", before.startsAt, after.startsAt)
    scalar("timezone", before.timezone, after.timezone)
    scalar("durationMinutes", before.durationMinutes, after.durationMinutes)
    scalar("location", before.location, after.location)
    scalar("description", before.description, after.description)
    ref(
      "customer",
      before.customer?.customerId,
      before.customer?.name,
      after.customer?.customerId,
      after.customer?.name,
    )
    scalar("openInvitation", before.openInvitation, after.openInvitation)
    scalar("openVisibility", before.openVisibility, after.openVisibility)
    scalar("numberOfStaffNeeded", before.numberOfStaffNeeded, after.numberOfStaffNeeded)
    ref(
      "organization",
      before.organization.organizationId,
      before.organization.name,
      after.organization.organizationId,
      after.organization.name,
    )

    val beforeInv = before.inventoryItems.associateBy { it.inventoryId }
    val afterInv = after.inventoryItems.associateBy { it.inventoryId }
    if (beforeInv != afterInv) {
      val added = (afterInv.keys - beforeInv.keys).sorted()
      val removed = (beforeInv.keys - afterInv.keys).sorted()
      val changedQty = afterInv.keys.intersect(beforeInv.keys)
        .filter { beforeInv[it]?.quantity != afterInv[it]?.quantity }
        .sorted()
      changes["inventoryItems"] = buildJsonObject {
        put("added", buildJsonArray {
          added.forEach { id ->
            val item = afterInv.getValue(id)
            add(buildJsonObject {
              put("inventoryId", JsonPrimitive(id))
              put("name", JsonPrimitive(item.itemName))
              put("quantity", JsonPrimitive(item.quantity))
            })
          }
        })
        put("removed", buildJsonArray {
          removed.forEach { id ->
            val item = beforeInv.getValue(id)
            add(buildJsonObject {
              put("inventoryId", JsonPrimitive(id))
              put("name", JsonPrimitive(item.itemName))
              put("quantity", JsonPrimitive(item.quantity))
            })
          }
        })
        put("quantityChanged", buildJsonArray {
          changedQty.forEach { id ->
            val beforeItem = beforeInv.getValue(id)
            val afterItem = afterInv.getValue(id)
            add(buildJsonObject {
              put("inventoryId", JsonPrimitive(id))
              put("name", JsonPrimitive(afterItem.itemName))
              put("fromQuantity", JsonPrimitive(beforeItem.quantity))
              put("toQuantity", JsonPrimitive(afterItem.quantity))
            })
          }
        })
      }
    }

    val beforeRsvps = before.rsvps.associateBy { it.userId }
    val afterRsvps = after.rsvps.associateBy { it.userId }
    if (beforeRsvps.keys != afterRsvps.keys) {
      val added = (afterRsvps.keys - beforeRsvps.keys).sorted()
      val removed = (beforeRsvps.keys - afterRsvps.keys).sorted()
      changes["invitedStaff"] = buildJsonObject {
        put("added", buildJsonArray {
          added.forEach { id ->
            val rsvp = afterRsvps.getValue(id)
            add(buildJsonObject {
              put("userId", JsonPrimitive(id))
              put("displayName", JsonPrimitive(rsvp.displayName))
            })
          }
        })
        put("removed", buildJsonArray {
          removed.forEach { id ->
            val rsvp = beforeRsvps.getValue(id)
            add(buildJsonObject {
              put("userId", JsonPrimitive(id))
              put("displayName", JsonPrimitive(rsvp.displayName))
            })
          }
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

private val RSVP_PAST_EVENT_GRACE_PERIOD: Duration = Duration.ofHours(24)
private const val DEFAULT_TIME_ZONE = "UTC"
