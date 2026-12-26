package alphainterplanetary.teven.service.event

import alphainterplanetary.teven.api.model.event.CreateEventRequest
import alphainterplanetary.teven.api.model.event.EventResponse
import alphainterplanetary.teven.api.model.event.StaffInviteDetails
import alphainterplanetary.teven.api.model.event.UpdateEventRequest
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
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
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EventServiceTest {

  private val eventDao: EventDao = mockk()
  private val organizationService: OrganizationService = mockk(relaxed = true)
  private val customerDao: CustomerDao = mockk(relaxed = true)
  private val inventoryDao: InventoryDao = mockk(relaxed = true)
  private val userDao: UserDao = mockk(relaxed = true)
  private val auditService: AuditService = mockk(relaxed = true)
  private val eventService = EventService(
    eventDao = eventDao,
    organizationService = organizationService,
    customerDao = customerDao,
    inventoryDao = inventoryDao,
    userDao = userDao,
    auditService = auditService,
  )

  private val authContext = AuthContext(
    userId = 10,
    organizationId = 5,
    permissions = setOf(Permission.MANAGE_EVENTS_ORGANIZATION),
  )

  private fun event(
    id: Int = 42,
    title: String = "Beach Day",
    startsAt: String = "2026-06-01T18:00:00Z",
    timezone: String = "UTC",
    deletedAt: String? = null,
  ): EventResponse = EventResponse(
    eventId = id,
    title = title,
    startsAt = startsAt,
    timezone = timezone,
    durationMinutes = 60,
    location = "Beach",
    description = "Fun",
    inventoryItems = emptyList(),
    customer = null,
    rsvps = emptyList(),
    organization = OrganizationResponse(
      organizationId = 5,
      name = "Org",
      contactInformation = "",
      timezone = "UTC",
    ),
    openInvitation = false,
    openVisibility = true,
    numberOfStaffNeeded = 1,
    deletedAt = deletedAt,
  )

  @Test
  fun `createEvent records CREATE audit`() = runBlocking {
    val created = event(id = 77, title = "New Event")
    coEvery { eventDao.createEvent(any(), any(), any(), any()) } returns created

    val result = eventService.createEvent(
      authContext = authContext,
      createEventRequest = CreateEventRequest(
        title = "New Event",
        startsAt = "2026-06-01T18:00:00Z",
        timezone = "UTC",
        durationMinutes = 60,
        organizationId = 5,
        inventoryItems = emptyList(),
        staffInvites = StaffInviteDetails(numberOfStaffNeeded = 1),
      ),
    )

    assertEquals(77, result.eventId)
    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.EVENT,
        entityId = 77,
        action = AuditAction.CREATE,
        details = capture(details),
      )
    }
    assertEquals(1, details.captured["version"]?.jsonPrimitive?.int)
    assertEquals("Created event", details.captured["summary"]?.jsonPrimitive?.content)
    assertEquals("New Event", details.captured["title"]?.jsonPrimitive?.content)
  }

  @Test
  fun `updateEvent records UPDATE audit with changed fields`() = runBlocking {
    val before = event(id = 42, title = "Before")
    val after = event(id = 42, title = "After")
    coEvery { eventDao.getEventById(42) } returns before
    coEvery { eventDao.updateEvent(any(), any(), any(), any(), any()) } returns after

    val result = eventService.updateEvent(
      authContext = authContext,
      eventId = 42,
      updateEventRequest = UpdateEventRequest(
        title = "After",
        startsAt = "2026-06-01T18:00:00Z",
        timezone = "UTC",
      ),
    )

    assertEquals("After", result?.title)
    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.EVENT,
        entityId = 42,
        action = AuditAction.UPDATE,
        details = capture(details),
      )
    }
    assertEquals(1, details.captured["version"]?.jsonPrimitive?.int)
    assertEquals("Updated event", details.captured["summary"]?.jsonPrimitive?.content)
    val titleChange = details.captured["changes"]!!.jsonObject["title"]!!.jsonObject
    assertEquals("Before", titleChange["from"]?.jsonPrimitive?.content)
    assertEquals("After", titleChange["to"]?.jsonPrimitive?.content)
  }

  @Test
  fun `updateEvent does not record audit when nothing changed`() = runBlocking {
    val before = event(id = 42, title = "Same")
    val after = event(id = 42, title = "Same")
    coEvery { eventDao.getEventById(42) } returns before
    coEvery { eventDao.updateEvent(any(), any(), any(), any(), any()) } returns after

    eventService.updateEvent(
      authContext = authContext,
      eventId = 42,
      updateEventRequest = UpdateEventRequest(
        title = "Same",
        startsAt = "2026-06-01T18:00:00Z",
        timezone = "UTC",
      ),
    )

    coVerify(exactly = 0) { auditService.record(any(), any(), any(), any(), any(), any()) }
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
