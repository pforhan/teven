package alphainterplanetary.teven.service.event

import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.customer.CustomerResponse
import alphainterplanetary.teven.api.model.event.CreateEventRequest
import alphainterplanetary.teven.api.model.event.EventConflictResponse
import alphainterplanetary.teven.api.model.event.EventInventoryItem
import alphainterplanetary.teven.api.model.event.EventResponse
import alphainterplanetary.teven.api.model.event.RsvpStatus
import alphainterplanetary.teven.api.model.event.StaffInviteDetails
import alphainterplanetary.teven.api.model.event.UpdateEventRequest
import alphainterplanetary.teven.api.model.inventory.InventoryItemResponse
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.core.BadRequestException
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.customer.CustomerDao
import alphainterplanetary.teven.data.event.EventDao
import alphainterplanetary.teven.data.inventory.InventoryDao
import alphainterplanetary.teven.data.user.UserDao
import alphainterplanetary.teven.service.audit.AuditService
import alphainterplanetary.teven.service.organization.OrganizationService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class EventServiceTest {

  private val eventDao: EventDao = mockk()
  private val organizationService: OrganizationService = mockk()
  private val customerDao: CustomerDao = mockk()
  private val inventoryDao: InventoryDao = mockk()
  private val userDao: UserDao = mockk()
  private val auditService: AuditService = mockk(relaxed = true)
  private val eventService = EventService(eventDao, organizationService, customerDao, inventoryDao, userDao, auditService)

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
    coEvery { eventDao.createEvent(any(), any(), any(), any()) } returns eventResponse()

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
    coVerify { eventDao.createEvent(any(), Instant.parse("2026-03-04T08:00:00Z"), "Europe/Berlin", any()) }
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
    val item = InventoryItemResponse(
      inventoryId = 42,
      name = "Tent",
      description = "",
      quantity = 1,
      organization = OrganizationResponse(1, "Acme", "contact@example.com", "Europe/Berlin"),
      events = emptyList(),
      eventCount = 0,
    )
    coEvery { inventoryDao.getInventoryItemById(42) } returns item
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
    coEvery { eventDao.updateEvent(any(), any(), any(), any(), any()) } returns eventResponse()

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
    coVerify { eventDao.updateEvent(1, any(), Instant.parse("2026-03-04T10:00:00Z"), "America/New_York", any()) }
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
      rsvps = listOf(RsvpStatus(2, "Staff", "staff@example.com", "needs_action", 1)),
    )
    coEvery { eventDao.getEventById(1) } returns lockedEvent
    coEvery { eventDao.getInventoryConflicts(1) } returns emptyList()
    val viewer = AuthContext(userId = 2, organizationId = 1, permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION))

    val result = eventService.getEventById(viewer, 1)

    assertEquals(1, result?.eventId)
  }

  @Test
  fun `get event by id returns locked down event for org manager`() = runBlocking {
    val lockedEvent = eventResponse().copy(openVisibility = false, openInvitation = false)
    coEvery { eventDao.getEventById(1) } returns lockedEvent
    coEvery { eventDao.getInventoryConflicts(1) } returns emptyList()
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
      rsvps = listOf(RsvpStatus(2, "Staff", "staff@example.com", "accepted", 2))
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
      rsvps = listOf(RsvpStatus(2, "Staff", "staff@example.com", "tentative", 2))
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

  @Test
  fun `get events rejects customer filter from another organization`() = runBlocking {
    val orgScoped = AuthContext(
      userId = 2,
      organizationId = 1,
      permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION),
    )
    val otherOrgCustomer = CustomerResponse(
      customerId = 99,
      name = "Other",
      phone = "",
      address = "",
      latitude = null,
      longitude = null,
      formattedAddress = null,
      notes = "",
      deletedAt = null,
      organization = OrganizationResponse(2, "Other Org", "", "UTC"),
    )
    coEvery { customerDao.getCustomerById(99, includeDeactivated = true) } returns otherOrgCustomer

    val exception = runCatching {
      eventService.getEvents(
        authContext = orgScoped,
        startDate = null,
        endDate = null,
        search = null,
        limit = null,
        offset = null,
        sortBy = null,
        sortOrder = "asc",
        organizationId = null,
        timezone = "UTC",
        customerId = 99,
      )
    }.exceptionOrNull()

    assertEquals(BadRequestException::class.java, exception?.javaClass)
    assertEquals("Invalid customer filter", exception?.message)
    coVerify(exactly = 0) { eventDao.getEvents(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `get events allows global viewer to filter by customer in selected organization`() = runBlocking {
    val globalViewer = AuthContext(
      userId = 1,
      organizationId = 1,
      permissions = setOf(Permission.VIEW_EVENTS_GLOBAL),
    )
    val customer = CustomerResponse(
      customerId = 5,
      name = "Acme Customer",
      phone = "",
      address = "",
      latitude = null,
      longitude = null,
      formattedAddress = null,
      notes = "",
      deletedAt = null,
      organization = OrganizationResponse(2, "Org 2", "", "UTC"),
    )
    coEvery { customerDao.getCustomerById(5, includeDeactivated = true) } returns customer
    coEvery { eventDao.getEvents(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
      PaginatedResponse(items = emptyList(), total = 0, offset = 0, limit = 0)

    eventService.getEvents(
      authContext = globalViewer,
      startDate = null,
      endDate = null,
      search = null,
      limit = null,
      offset = null,
      sortBy = null,
      sortOrder = "asc",
      organizationId = 2,
      timezone = "UTC",
      customerId = 5,
    )

    coVerify {
      eventDao.getEvents(
        organizationId = 2,
        customerId = 5,
        inventoryId = null,
        startInstant = null,
        endExclusiveInstant = null,
        search = null,
        limit = null,
        offset = null,
        sortBy = null,
        sortOrder = "asc",
        visibilityUserId = 1,
        visibilityRestrictToOpenOrRsvp = true,
        visibilityManagedOrganizationId = null,
      )
    }
  }

  @Test
  fun `create event rejects customer from another organization`() = runBlocking {
    val otherOrgCustomer = CustomerResponse(
      customerId = 9,
      name = "Other",
      phone = "",
      address = "",
      latitude = null,
      longitude = null,
      formattedAddress = null,
      notes = "",
      deletedAt = null,
      organization = OrganizationResponse(2, "Other Org", "", "UTC"),
    )
    coEvery { customerDao.getCustomerById(9, includeDeactivated = false) } returns otherOrgCustomer

    val exception = runCatching {
      eventService.createEvent(
        authContext = authContext,
        createEventRequest = CreateEventRequest(
          title = "Launch",
          durationMinutes = 60,
          inventoryItems = emptyList(),
          staffInvites = StaffInviteDetails(numberOfStaffNeeded = 2),
          organizationId = 1,
          startsAt = "2026-03-04T08:00:00Z",
          timezone = "Europe/Berlin",
          customerId = 9,
        ),
      )
    }.exceptionOrNull()

    assertEquals(BadRequestException::class.java, exception?.javaClass)
    assertEquals("Invalid customer reference", exception?.message)
    coVerify(exactly = 0) { eventDao.createEvent(any(), any(), any(), any()) }
  }

  @Test
  fun `create event rejects inventory from another organization`() = runBlocking {
    val otherOrgItem = InventoryItemResponse(
      inventoryId = 7,
      name = "Tent",
      description = "",
      quantity = 1,
      organization = OrganizationResponse(2, "Other Org", "", "UTC"),
      events = emptyList(),
      eventCount = 0,
    )
    coEvery { inventoryDao.getInventoryItemById(7) } returns otherOrgItem

    val exception = runCatching {
      eventService.createEvent(
        authContext = authContext,
        createEventRequest = CreateEventRequest(
          title = "Launch",
          durationMinutes = 60,
          inventoryItems = listOf(EventInventoryItem(inventoryId = 7, itemName = "Tent", quantity = 1)),
          staffInvites = StaffInviteDetails(numberOfStaffNeeded = 2),
          organizationId = 1,
          startsAt = "2026-03-04T08:00:00Z",
          timezone = "Europe/Berlin",
        ),
      )
    }.exceptionOrNull()

    assertEquals(BadRequestException::class.java, exception?.javaClass)
    assertEquals("Invalid inventory reference", exception?.message)
    coVerify(exactly = 0) { eventDao.createEvent(any(), any(), any(), any()) }
  }


  @Test
  fun `rsvp rejects a deleted event`() = runBlocking {
    coEvery { eventDao.getEventById(1) } returns eventResponse().copy(deletedAt = "2026-10-30T12:00:00Z")

    val exception = runCatching {
      eventService.rsvpToEvent(
        authContext = AuthContext(userId = 1, organizationId = 1, permissions = setOf(Permission.ASSIGN_TO_EVENTS_SELF)),
        eventId = 1,
        userId = 1,
        availability = "accepted",
      )
    }.exceptionOrNull()

    assertEquals(BadRequestException::class.java, exception?.javaClass)
    assertEquals("Event has been deleted", exception?.message)
  }

  @Test
  fun `update rejects a deleted event`() = runBlocking {
    coEvery { eventDao.getEventById(1) } returns eventResponse().copy(deletedAt = "2026-10-30T12:00:00Z")

    val exception = runCatching {
      eventService.updateEvent(
        authContext = AuthContext(userId = 1, organizationId = 1, permissions = setOf(Permission.MANAGE_EVENTS_ORGANIZATION)),
        eventId = 1,
        updateEventRequest = UpdateEventRequest(title = "New title"),
      )
    }.exceptionOrNull()

    assertEquals(BadRequestException::class.java, exception?.javaClass)
    assertEquals("Event has been deleted", exception?.message)
  }

  @Test
  fun `delete soft-deletes event and records audit`() = runBlocking {
    coEvery { eventDao.getEventById(1) } returns eventResponse()
    coEvery { eventDao.deleteEvent(1) } returns true

    val result = eventService.deleteEvent(
      authContext = AuthContext(userId = 7, organizationId = 1, permissions = setOf(Permission.MANAGE_EVENTS_ORGANIZATION)),
      eventId = 1,
    )

    assertEquals(true, result)
    coVerify(exactly = 1) { eventDao.deleteEvent(1) }
    coVerify(exactly = 1) {
      auditService.record(
        authContext = any(),
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.EVENT,
        entityId = 1,
        action = alphainterplanetary.teven.core.audit.AuditAction.DELETE,
        details = null,
      )
    }
  }

  @Test
  fun `restore event returns conflicts but still restores`() = runBlocking {
    val deleted = eventResponse().copy(deletedAt = "2026-05-01T00:00:00Z")
    val restored = eventResponse()
    val conflict = EventConflictResponse(
      type = "INVENTORY_OVERBOOKED",
      inventoryId = 10,
      inventoryName = "Tent",
      quantityRequested = 2,
      quantityAvailable = 1,
      quantityCommitted = 2,
      overlappingEventIds = listOf(2),
      message = "Inventory \"Tent\" is overbooked: needs 2 across overlapping events but only 1 available.",
    )
    coEvery { eventDao.getEventById(1) } returnsMany listOf(deleted, restored)
    coEvery { eventDao.restoreEvent(1) } returns true
    coEvery { eventDao.getInventoryConflicts(1) } returns listOf(conflict)

    val result = eventService.restoreEvent(
      AuthContext(userId = 7, organizationId = 1, permissions = setOf(Permission.MANAGE_EVENTS_ORGANIZATION)),
      1,
    )

    assertNotNull(result)
    assertEquals(null, result?.deletedAt)
    assertEquals(1, result?.conflicts?.size)
    assertEquals("INVENTORY_OVERBOOKED", result?.conflicts?.first()?.type)
    coVerify(exactly = 1) { eventDao.restoreEvent(1) }
    coVerify(exactly = 1) {
      auditService.record(
        authContext = any(),
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.EVENT,
        entityId = 1,
        action = alphainterplanetary.teven.core.audit.AuditAction.RESTORE,
        details = null,
      )
    }
  }

  @Test
  fun `get event by id includes inventory conflicts`() = runBlocking {
    val event = eventResponse()
    val conflict = EventConflictResponse(type = "INVENTORY_OVERBOOKED", message = "conflict")
    coEvery { eventDao.getEventById(1) } returns event
    coEvery { eventDao.getInventoryConflicts(1) } returns listOf(conflict)
    val viewer = AuthContext(userId = 2, organizationId = 1, permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION))

    val result = eventService.getEventById(viewer, 1)

    assertEquals(1, result?.conflicts?.size)
  }

  @Test
  fun `get rsvp overlaps returns overlaps for visible event`() = runBlocking {
    val event = eventResponse()
    val overlap = EventConflictResponse(type = "RSVP_OVERLAP", overlappingEventIds = listOf(2), message = "Overlaps")
    coEvery { eventDao.getEventById(1) } returns event
    coEvery { eventDao.getRsvpOverlaps(2, 1) } returns listOf(overlap)
    val viewer = AuthContext(userId = 2, organizationId = 1, permissions = setOf(Permission.VIEW_EVENTS_ORGANIZATION))

    val result = eventService.getRsvpOverlaps(viewer, 1)

    assertEquals(1, result.size)
    assertEquals("RSVP_OVERLAP", result.first().type)
  }

  @Test
  fun `createEvent records CREATE audit`() = runBlocking {
    val created = eventResponse().copy(eventId = 77, title = "New Event")
    coEvery { eventDao.createEvent(any(), any(), any(), any()) } returns created

    val result = eventService.createEvent(
      authContext = authContext,
      createEventRequest = CreateEventRequest(
        title = "New Event",
        startsAt = "2026-03-04T08:00:00Z",
        timezone = "Europe/Berlin",
        durationMinutes = 60,
        organizationId = 1,
        inventoryItems = emptyList(),
        staffInvites = StaffInviteDetails(numberOfStaffNeeded = 1),
      ),
    )

    assertEquals(77, result.eventId)
    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.EVENT,
        entityId = 77,
        action = alphainterplanetary.teven.core.audit.AuditAction.CREATE,
        details = capture(details),
      )
    }
    assertEquals(1, details.captured["version"]?.jsonPrimitive?.int)
    assertEquals("Created event", details.captured["summary"]?.jsonPrimitive?.content)
    assertEquals("New Event", details.captured["title"]?.jsonPrimitive?.content)
  }

  @Test
  fun `updateEvent records UPDATE audit with changed fields`() = runBlocking {
    val before = eventResponse().copy(eventId = 42, title = "Before")
    val after = eventResponse().copy(eventId = 42, title = "After")
    coEvery { eventDao.getEventById(42) } returns before
    coEvery { eventDao.updateEvent(any(), any(), any(), any(), any()) } returns after

    val result = eventService.updateEvent(
      authContext = authContext,
      eventId = 42,
      updateEventRequest = UpdateEventRequest(
        title = "After",
        startsAt = "2026-03-04T08:00:00Z",
        timezone = "Europe/Berlin",
      ),
    )

    assertEquals("After", result?.title)
    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.EVENT,
        entityId = 42,
        action = alphainterplanetary.teven.core.audit.AuditAction.UPDATE,
        details = capture(details),
      )
    }
    assertEquals(1, details.captured["version"]?.jsonPrimitive?.int)
    val titleChange = details.captured["changes"]!!.jsonObject["title"]!!.jsonObject
    assertEquals("Before", titleChange["from"]?.jsonPrimitive?.content)
    assertEquals("After", titleChange["to"]?.jsonPrimitive?.content)
  }

  @Test
  fun `updateEvent does not record audit when nothing changed`() = runBlocking {
    val before = eventResponse().copy(eventId = 42, title = "Same")
    val after = eventResponse().copy(eventId = 42, title = "Same")
    coEvery { eventDao.getEventById(42) } returns before
    coEvery { eventDao.updateEvent(any(), any(), any(), any(), any()) } returns after

    eventService.updateEvent(
      authContext = authContext,
      eventId = 42,
      updateEventRequest = UpdateEventRequest(
        title = "Same",
        startsAt = "2026-03-04T08:00:00Z",
        timezone = "Europe/Berlin",
      ),
    )

    coVerify(exactly = 0) {
      auditService.record(any(), any(), any(), any(), any(), any())
    }
  }

  @Test
  fun `updateEvent does not record audit when event is missing`() = runBlocking {
    coEvery { eventDao.getEventById(99) } returns null

    val result = eventService.updateEvent(
      authContext = authContext,
      eventId = 99,
      updateEventRequest = UpdateEventRequest(title = "Nope"),
    )

    assertEquals(null, result)
    coVerify(exactly = 0) { auditService.record(any(), any(), any(), any(), any(), any()) }
  }
}
