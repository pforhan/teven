package alphainterplanetary.teven.service.event

import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.event.CreateEventRequest
import alphainterplanetary.teven.api.model.event.EventResponse
import alphainterplanetary.teven.api.model.event.RsvpStatus
import alphainterplanetary.teven.api.model.event.StaffInviteDetails
import alphainterplanetary.teven.api.model.event.UpdateEventRequest
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.core.BadRequestException
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.event.EventDao
import alphainterplanetary.teven.service.organization.OrganizationService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class EventServiceTest {

  private val eventDao: EventDao = mockk()
  private val organizationService: OrganizationService = mockk()
  private val eventService = EventService(eventDao, organizationService)

  private val authContext =
      AuthContext(userId = 1, organizationId = 1, permissions = setOf(Permission.MANAGE_EVENTS_GLOBAL))

  private fun eventResponse(): EventResponse =
      EventResponse(
        eventId = 1,
        title = "Launch",
        startsAt = "2026-03-04T08:00:00Z",
        timezone = "Europe/Berlin",
        durationMinutes = 60,
        location = null,
        latitude = null,
        longitude = null,
        formattedAddress = null,
        description = null,
        inventoryItems = emptyList(),
        customer = null,
        rsvps = emptyList(),
        organization =
            OrganizationResponse(
              organizationId = 1,
              name = "Acme",
              contactInformation = "contact@example.com",
              timezone = "Europe/Berlin",
            ),
        openInvitation = false,
        openVisibility = true,
        numberOfStaffNeeded = 0,
      )

  @Test
  fun `create event with an instant and a zone stores the instant and the zone`() = runBlocking {
    coEvery { eventDao.createEvent(any(), any(), any()) } returns eventResponse()

    val response =
        eventService.createEvent(
          authContext = authContext,
          createEventRequest =
              CreateEventRequest(
                title = "Launch",
                durationMinutes = 60,
                inventoryItems = emptyList(),
                staffInvites = StaffInviteDetails(numberOfStaffNeeded = 2),
                organizationId = 1,
                startsAt = "2026-03-04T08:00:00Z",
                timezone = "Europe/Berlin",
              ),
        )

    assertEquals("Europe/Berlin", response.timezone)
    coVerify { eventDao.createEvent(any(), Instant.parse("2026-03-04T08:00:00Z"), "Europe/Berlin") }
  }

  @Test
  fun `create event rejects a naive instant`() = runBlocking {
    val exception =
        runCatching {
          eventService.createEvent(
            authContext = authContext,
            createEventRequest =
                CreateEventRequest(
                  title = "Launch",
                  durationMinutes = 60,
                  inventoryItems = emptyList(),
                  staffInvites = StaffInviteDetails(numberOfStaffNeeded = 2),
                  organizationId = 1,
                  startsAt = "2026-03-04T09:00:00",
                  timezone = "Europe/Berlin",
                ),
          )
        }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(BadRequestException::class.java, exception!!.javaClass)
  }

  @Test
  fun `create event rejects a malformed instant`() = runBlocking {
    val exception =
        runCatching {
          eventService.createEvent(
            authContext = authContext,
            createEventRequest =
                CreateEventRequest(
                  title = "Launch",
                  durationMinutes = 60,
                  inventoryItems = emptyList(),
                  staffInvites = StaffInviteDetails(numberOfStaffNeeded = 2),
                  organizationId = 1,
                  startsAt = "not-a-timestamp",
                  timezone = "Europe/Berlin",
                ),
          )
        }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(BadRequestException::class.java, exception!!.javaClass)
  }

  @Test
  fun `create event rejects an unknown zone`() = runBlocking {
    val exception =
        runCatching {
          eventService.createEvent(
            authContext = authContext,
            createEventRequest =
                CreateEventRequest(
                  title = "Launch",
                  durationMinutes = 60,
                  inventoryItems = emptyList(),
                  staffInvites = StaffInviteDetails(numberOfStaffNeeded = 2),
                  organizationId = 1,
                  startsAt = "2026-03-04T08:00:00Z",
                  timezone = "Mars/Olympus_Mons",
                ),
          )
        }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(BadRequestException::class.java, exception!!.javaClass)
  }

  @Test
  fun `get events converts a local date range into an instant range in the requested zone`() = runBlocking {
    coEvery { eventDao.getEvents(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
        PaginatedResponse(items = emptyList(), total = 0, offset = 0, limit = 0)

    val result =
        eventService.getEvents(
          authContext = authContext,
          startDate = "2026-03-04",
          endDate = "2026-03-05",
          search = null,
          limit = null,
          offset = null,
          sortBy = null,
          sortOrder = "asc",
          organizationId = null,
          timezone = "Europe/Berlin",
        )

    assertNotNull(result)
    coVerify {
      eventDao.getEvents(
        organizationId = 1,
        customerId = null,
        inventoryId = null,
        startInstant = Instant.parse("2026-03-03T23:00:00Z"),
        endExclusiveInstant = Instant.parse("2026-03-05T23:00:00Z"),
        search = null,
        limit = null,
        offset = null,
        sortBy = null,
        sortOrder = "asc",
        visibilityUserId = 1,
        visibilityRestrictToOpenOrRsvp = false,
        visibilityManagedOrganizationId = null,
      )
    }
  }

  @Test
  fun `get events converts a Pacific Auckland date range so the month boundaries include the local day`() = runBlocking {
    coEvery { eventDao.getEvents(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
        PaginatedResponse(items = emptyList(), total = 0, offset = 0, limit = 0)

    eventService.getEvents(
      authContext = authContext,
      startDate = "2026-03-01",
      endDate = "2026-03-31",
      search = null,
      limit = null,
      offset = null,
      sortBy = null,
      sortOrder = "asc",
      organizationId = null,
      timezone = "Pacific/Auckland",
    )

    coVerify {
      eventDao.getEvents(
        organizationId = 1,
        customerId = null,
        inventoryId = null,
        startInstant = Instant.parse("2026-02-28T11:00:00Z"),
        endExclusiveInstant = Instant.parse("2026-03-31T11:00:00Z"),
        search = null,
        limit = null,
        offset = null,
        sortBy = null,
        sortOrder = "asc",
        visibilityUserId = 1,
        visibilityRestrictToOpenOrRsvp = false,
        visibilityManagedOrganizationId = null,
      )
    }
  }

  @Test
  fun `get events covers a 25-hour fall-back day with an exclusive end`() = runBlocking {
    coEvery { eventDao.getEvents(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
        PaginatedResponse(items = emptyList(), total = 0, offset = 0, limit = 0)

    eventService.getEvents(
      authContext = authContext,
      startDate = "2026-11-01",
      endDate = "2026-11-01",
      search = null,
      limit = null,
      offset = null,
      sortBy = null,
      sortOrder = "asc",
      organizationId = null,
      timezone = "America/New_York",
    )

    coVerify {
      eventDao.getEvents(
        organizationId = 1,
        customerId = null,
        inventoryId = null,
        startInstant = Instant.parse("2026-11-01T04:00:00Z"),
        endExclusiveInstant = Instant.parse("2026-11-02T05:00:00Z"),
        search = null,
        limit = null,
        offset = null,
        sortBy = null,
        sortOrder = "asc",
        visibilityUserId = 1,
        visibilityRestrictToOpenOrRsvp = false,
        visibilityManagedOrganizationId = null,
      )
    }
  }

  @Test
  fun `get events uses the caller organization zone when timezone is absent`() = runBlocking {
    coEvery { organizationService.getOrganizationZone(1) } returns "Europe/Berlin"
    coEvery { eventDao.getEvents(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
        PaginatedResponse(items = emptyList(), total = 0, offset = 0, limit = 0)

    eventService.getEvents(
      authContext = authContext,
      startDate = "2026-03-04",
      endDate = "2026-03-05",
      search = null,
      limit = null,
      offset = null,
      sortBy = null,
      sortOrder = "asc",
      organizationId = null,
      timezone = null,
    )

    coVerify {
      eventDao.getEvents(
        organizationId = 1,
        customerId = null,
        inventoryId = null,
        startInstant = Instant.parse("2026-03-03T23:00:00Z"),
        endExclusiveInstant = Instant.parse("2026-03-05T23:00:00Z"),
        search = null,
        limit = null,
        offset = null,
        sortBy = null,
        sortOrder = "asc",
        visibilityUserId = 1,
        visibilityRestrictToOpenOrRsvp = false,
        visibilityManagedOrganizationId = null,
      )
    }
  }

  @Test
  fun `get events falls back to utc when timezone is absent and no organization zone applies`() = runBlocking {
    coEvery { organizationService.getOrganizationZone(1) } returns null
    coEvery { eventDao.getEvents(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
        PaginatedResponse(items = emptyList(), total = 0, offset = 0, limit = 0)

    eventService.getEvents(
      authContext = authContext,
      startDate = "2026-03-04",
      endDate = "2026-03-05",
      search = null,
      limit = null,
      offset = null,
      sortBy = null,
      sortOrder = "asc",
      organizationId = null,
      timezone = null,
    )

    coVerify {
      eventDao.getEvents(
        organizationId = 1,
        customerId = null,
        inventoryId = null,
        startInstant = Instant.parse("2026-03-04T00:00:00Z"),
        endExclusiveInstant = Instant.parse("2026-03-06T00:00:00Z"),
        search = null,
        limit = null,
        offset = null,
        sortBy = null,
        sortOrder = "asc",
        visibilityUserId = 1,
        visibilityRestrictToOpenOrRsvp = false,
        visibilityManagedOrganizationId = null,
      )
    }
  }

  @Test
  fun `get events passes inventory filter through`() = runBlocking {
    coEvery { eventDao.getEvents(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
        PaginatedResponse(items = emptyList(), total = 0, offset = 0, limit = 0)

    eventService.getEvents(
      authContext = authContext,
      startDate = null,
      endDate = null,
      search = null,
      limit = null,
      offset = null,
      sortBy = null,
      sortOrder = "asc",
      organizationId = null,
      timezone = "UTC",
      inventoryId = 42,
    )

    coVerify {
      eventDao.getEvents(
        organizationId = 1,
        customerId = null,
        inventoryId = 42,
        startInstant = null,
        endExclusiveInstant = null,
        search = null,
        limit = null,
        offset = null,
        sortBy = null,
        sortOrder = "asc",
        visibilityUserId = 1,
        visibilityRestrictToOpenOrRsvp = false,
        visibilityManagedOrganizationId = null,
      )
    }
  }

  @Test
  fun `update event sends a new instant and zone together`() = runBlocking {
    coEvery { eventDao.getEventById(1) } returns eventResponse()
    coEvery { eventDao.updateEvent(any(), any(), any(), any()) } returns eventResponse()

    val updated =
        eventService.updateEvent(
          authContext = authContext,
          eventId = 1,
          updateEventRequest =
              UpdateEventRequest(
                startsAt = "2026-03-04T10:00:00Z",
                timezone = "America/New_York",
              ),
        )

    assertEquals(1, updated?.eventId)
    coVerify { eventDao.updateEvent(1, any(), Instant.parse("2026-03-04T10:00:00Z"), "America/New_York") }
  }

  @Test
  fun `update event rejects a lone starts at`() = runBlocking {
    coEvery { eventDao.getEventById(1) } returns eventResponse()

    val exception =
        runCatching {
          eventService.updateEvent(
            authContext = authContext,
            eventId = 1,
            updateEventRequest = UpdateEventRequest(startsAt = "2026-03-04T10:00:00Z"),
          )
        }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(BadRequestException::class.java, exception!!.javaClass)
  }

  @Test
  fun `update event rejects a malformed instant`() = runBlocking {
    coEvery { eventDao.getEventById(1) } returns eventResponse()

    val exception =
        runCatching {
          eventService.updateEvent(
            authContext = authContext,
            eventId = 1,
            updateEventRequest =
                UpdateEventRequest(
                  startsAt = "not-a-timestamp",
                  timezone = "America/New_York",
                ),
          )
        }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(BadRequestException::class.java, exception!!.javaClass)
  }

  @Test
  fun `get event by id returns null for locked down event without rsvp or manage permission`() = runBlocking {
    val lockedEvent = eventResponse().copy(openVisibility = false, openInvitation = false)
    coEvery { eventDao.getEventById(1) } returns lockedEvent
    val viewer = AuthContext(userId = 2, organizationId = 1, permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION))

    val result = eventService.getEventById(viewer, 1)

    assertEquals(null, result)
  }

  @Test
  fun `get event by id returns locked down event when user has rsvp row`() = runBlocking {
    val lockedEvent = eventResponse().copy(
      openVisibility = false,
      openInvitation = false,
      rsvps = listOf(RsvpStatus(2, "Staff", "staff@example.com", "needs_action")),
    )
    coEvery { eventDao.getEventById(1) } returns lockedEvent
    val viewer = AuthContext(userId = 2, organizationId = 1, permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION))

    val result = eventService.getEventById(viewer, 1)

    assertEquals(1, result?.eventId)
  }

  @Test
  fun `get event by id returns locked down event for org manager`() = runBlocking {
    val lockedEvent = eventResponse().copy(openVisibility = false, openInvitation = false)
    coEvery { eventDao.getEventById(1) } returns lockedEvent
    val manager = AuthContext(userId = 2, organizationId = 1, permissions = setOf(Permission.MANAGE_EVENTS_ORGANIZATION))

    val result = eventService.getEventById(manager, 1)

    assertEquals(1, result?.eventId)
  }

  @Test
  fun `rsvp to invisible locked down event returns not found`() = runBlocking {
    val lockedEvent = eventResponse().copy(openVisibility = false, openInvitation = false)
    coEvery { eventDao.getEventById(1) } returns lockedEvent
    val staff = AuthContext(userId = 2, organizationId = 1, permissions = setOf(Permission.ASSIGN_TO_EVENTS_SELF))

    val exception = runCatching { eventService.rsvpToEvent(staff, 1, 2, "accepted") }.exceptionOrNull()

    assertEquals(NoSuchElementException::class.java, exception?.javaClass)
  }

  @Test
  fun `rsvp requires assign to events self permission`() = runBlocking {
    val event = eventResponse().copy(openVisibility = true)
    coEvery { eventDao.getEventById(1) } returns event
    val viewer = AuthContext(userId = 2, organizationId = 1, permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION))

    val exception = runCatching { eventService.rsvpToEvent(viewer, 1, 2, "accepted") }.exceptionOrNull()

    assertEquals(IllegalAccessException::class.java, exception?.javaClass)
  }

  @Test
  fun `rsvp succeeds for open invitation same-org user with self assign`() = runBlocking {
    val event = eventResponse().copy(
      openVisibility = false,
      openInvitation = true,
      startsAt = Instant.now().plus(Duration.ofHours(2)).toString(),
    )
    coEvery { eventDao.getEventById(1) } returns event
    coEvery { eventDao.rsvpToEvent(1, 2, "accepted") } returns event.copy(
      rsvps = listOf(RsvpStatus(2, "Staff", "staff@example.com", "accepted"))
    )
    val staff = AuthContext(
      userId = 2,
      organizationId = 1,
      permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION, Permission.ASSIGN_TO_EVENTS_SELF),
    )

    val result = eventService.rsvpToEvent(staff, 1, 2, "accepted")

    assertEquals(1, result.eventId)
    coVerify { eventDao.rsvpToEvent(1, 2, "accepted") }
  }

  @Test
  fun `rsvp is denied for open visibility only event without invitation, row, or manage permission`() = runBlocking {
    val event = eventResponse().copy(openVisibility = true, openInvitation = false)
    coEvery { eventDao.getEventById(1) } returns event
    val staff = AuthContext(
      userId = 2,
      organizationId = 1,
      permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION, Permission.ASSIGN_TO_EVENTS_SELF),
    )

    val exception = runCatching { eventService.rsvpToEvent(staff, 1, 2, "accepted") }.exceptionOrNull()

    assertEquals(IllegalAccessException::class.java, exception?.javaClass)
    coVerify(exactly = 0) { eventDao.rsvpToEvent(any(), any(), any()) }
  }

  @Test
  fun `rsvp is rejected when event started more than 24 hours ago`() = runBlocking {
    val event = eventResponse().copy(
      openInvitation = true,
      startsAt = Instant.now().minus(Duration.ofHours(25)).toString(),
    )
    coEvery { eventDao.getEventById(1) } returns event
    val staff = AuthContext(
      userId = 2,
      organizationId = 1,
      permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION, Permission.ASSIGN_TO_EVENTS_SELF),
    )

    val exception = runCatching { eventService.rsvpToEvent(staff, 1, 2, "accepted") }.exceptionOrNull()

    assertEquals(BadRequestException::class.java, exception?.javaClass)
    assertEquals("This event is too far in the past to RSVP", exception?.message)
    coVerify(exactly = 0) { eventDao.rsvpToEvent(any(), any(), any()) }
  }

  @Test
  fun `rsvp is allowed within 24 hours after event start`() = runBlocking {
    val event = eventResponse().copy(
      openInvitation = true,
      startsAt = Instant.now().minus(Duration.ofHours(23)).toString(),
    )
    coEvery { eventDao.getEventById(1) } returns event
    coEvery { eventDao.rsvpToEvent(1, 2, "tentative") } returns event.copy(
      rsvps = listOf(RsvpStatus(2, "Staff", "staff@example.com", "tentative"))
    )
    val staff = AuthContext(
      userId = 2,
      organizationId = 1,
      permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION, Permission.ASSIGN_TO_EVENTS_SELF),
    )

    val result = eventService.rsvpToEvent(staff, 1, 2, "tentative")

    assertEquals(1, result.eventId)
    coVerify { eventDao.rsvpToEvent(1, 2, "tentative") }
  }

  @Test
  fun `get events restricts visibility for org viewer and allows managed org events`() = runBlocking {
    coEvery { eventDao.getEvents(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
        PaginatedResponse(items = emptyList(), total = 0, offset = 0, limit = 0)
    val manager = AuthContext(
      userId = 2,
      organizationId = 1,
      permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION, Permission.MANAGE_EVENTS_ORGANIZATION),
    )

    eventService.getEvents(
      authContext = manager,
      startDate = null,
      endDate = null,
      search = null,
      limit = null,
      offset = null,
      sortBy = null,
      sortOrder = "asc",
      organizationId = null,
      timezone = "UTC",
    )

    coVerify {
      eventDao.getEvents(
        organizationId = 1,
        customerId = null,
        inventoryId = null,
        startInstant = null,
        endExclusiveInstant = null,
        search = null,
        limit = null,
        offset = null,
        sortBy = null,
        sortOrder = "asc",
        visibilityUserId = 2,
        visibilityRestrictToOpenOrRsvp = true,
        visibilityManagedOrganizationId = 1,
      )
    }
  }

}
