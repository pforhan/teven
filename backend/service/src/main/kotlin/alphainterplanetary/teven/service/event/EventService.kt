package alphainterplanetary.teven.service.event

import alphainterplanetary.teven.api.model.event.CreateEventRequest
import alphainterplanetary.teven.api.model.event.EventResponse
import alphainterplanetary.teven.api.model.event.UpdateEventRequest
import alphainterplanetary.teven.core.BadRequestException
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.event.EventDao
import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.service.organization.OrganizationService
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

class EventService(
  private val eventDao: EventDao,
  private val organizationService: OrganizationService,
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

    val timezone = resolveZone(requestWithOrgId.timezone)
    val startsAt =
        parseInstant(requestWithOrgId.startsAt) ?: throw BadRequestException("Invalid event startsAt")

    return eventDao.createEvent(requestWithOrgId, startsAt, timezone)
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
  ): PaginatedResponse<EventResponse> {
    val organizationIdToUse = if (authContext.hasPermission(Permission.VIEW_EVENTS_GLOBAL)) {
      organizationId
    } else {
      authContext.organizationId
    }
    val zone = resolveZone(timezone ?: defaultZone(organizationIdToUse ?: authContext.organizationId, authContext))
    val startInstant =
        startDate?.let { LocalDate.parse(it).atStartOfDay(ZoneId.of(zone)).toInstant() }
    val endExclusiveInstant =
        endDate?.let { LocalDate.parse(it).plusDays(1).atStartOfDay(ZoneId.of(zone)).toInstant() }

    val canManageAll = authContext.hasPermission(Permission.MANAGE_EVENTS_GLOBAL)
    val canManageOrg = authContext.hasPermission(Permission.MANAGE_EVENTS_ORGANIZATION)
    val restrictToOpenOrRsvp = !canManageAll

    return eventDao.getEvents(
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
    )
  }

  suspend fun getEventById(authContext: AuthContext, eventId: Int): EventResponse? {
    val event = eventDao.getEventById(eventId) ?: return null
    return if (canViewEvent(authContext, event)) event else null
  }

  suspend fun updateEvent(
    authContext: AuthContext,
    eventId: Int,
    updateEventRequest: UpdateEventRequest,
  ): EventResponse? {
    val event = eventDao.getEventById(eventId)
      ?: return null // Event not found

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

    return eventDao.updateEvent(eventId, requestWithOrgId, startsAt, timezone)
  }

  suspend fun deleteEvent(authContext: AuthContext, eventId: Int): Boolean {
    val event = eventDao.getEventById(eventId)
      ?: return false // Event not found

    if (!authContext.hasPermission(Permission.MANAGE_EVENTS_GLOBAL) && event.organization.organizationId != authContext.organizationId) {
      throw IllegalAccessException("User not authorized to delete events outside their organization")
    }
    return eventDao.deleteEvent(eventId)
  }

  suspend fun rsvpToEvent(
    authContext: AuthContext,
    eventId: Int,
    userId: Int,
    availability: String,
  ): EventResponse {
    val event = eventDao.getEventById(eventId)
      ?: throw NoSuchElementException("Event not found")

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

}

private val RSVP_PAST_EVENT_GRACE_PERIOD: Duration = Duration.ofHours(24)
private const val DEFAULT_TIME_ZONE = "UTC"
