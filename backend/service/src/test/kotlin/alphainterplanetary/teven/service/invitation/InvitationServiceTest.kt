package alphainterplanetary.teven.service.invitation

import alphainterplanetary.teven.api.model.invitation.AcceptInvitationRequest
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.api.model.role.RoleResponse
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.service.RoleService
import alphainterplanetary.teven.core.service.UserService
import alphainterplanetary.teven.core.user.DeleteInvitationStatus
import alphainterplanetary.teven.core.user.Invitation
import alphainterplanetary.teven.data.invitation.InvitationDao
import alphainterplanetary.teven.service.audit.AuditService
import alphainterplanetary.teven.service.organization.OrganizationService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class InvitationServiceTest {

  private val invitationDao: InvitationDao = mockk()
  private val roleService: RoleService = mockk()
  private val userService: UserService = mockk()
  private val organizationService: OrganizationService = mockk()
  private val auditService: AuditService = mockk(relaxed = true)
  private val clock: Clock = Clock.fixed(Instant.parse("2026-10-30T12:00:00Z"), ZoneOffset.UTC)
  private val invitationService =
    InvitationService(invitationDao, roleService, userService, organizationService, auditService, clock)

  private fun invitation(expiringAt: Instant, note: String? = null): Invitation =
    Invitation(
      id = 1,
      organizationId = 1,
      organizationName = "Test Org",
      roleId = 1,
      roleName = "Organizer",
      token = "token",
      expiresAt = expiringAt,
      usedByUserId = null,
      createdAt = Instant.parse("2026-10-23T12:00:00Z"),
      note = note,
    )

  @Test
  fun `validate invitation should accept a token that is not expired`() = runBlocking {
    coEvery { invitationDao.getInvitationByToken("token") } returns invitation(
      expiringAt = Instant.parse("2026-11-06T12:00:00Z"),
      note = "Welcome to the team",
    )
    coEvery { organizationService.isOrganizationDisabled(1) } returns false

    val result = invitationService.validateInvitation("token")

    assertNotNull(result)
    assertEquals("Welcome to the team", result?.note)
  }

  @Test
  fun `validate invitation should reject a token that has expired`() = runBlocking {
    coEvery { invitationDao.getInvitationByToken("token") } returns invitation(
      expiringAt = Instant.parse("2026-10-23T12:00:00Z"),
    )

    val result = invitationService.validateInvitation("token")

    assertNull(result)
  }

  @Test
  fun `accept invitation should reject an expired invitation`() = runBlocking {
    coEvery { invitationDao.getInvitationByToken("token") } returns invitation(
      expiringAt = Instant.parse("2026-10-23T12:00:00Z"),
    )
    coEvery { organizationService.isOrganizationDisabled(1) } returns false

    val response = invitationService.acceptInvitation(
      AcceptInvitationRequest(
        token = "token",
        username = "newuser",
        password = "password",
        email = "new@example.com",
        displayName = "New User",
      ),
    )

    assertFalse(response.success)
    assertEquals("Invitation has expired.", response.message)
  }

  @Test
  fun `generate invitation should round trip an offset bearing expiry as an instant`() = runBlocking {
    val authContext = AuthContext(userId = 1, organizationId = 1, permissions = emptySet())
    coEvery { invitationDao.createInvitation(1, 1, any(), Instant.parse("2026-11-06T10:30:00Z"), null) } returns invitation(
      expiringAt = Instant.parse("2026-11-06T10:30:00Z"),
    )
    coEvery { roleService.getRoleById(1) } returns RoleResponse(roleId = 1, roleName = "Organizer", permissions = emptyList())
    coEvery { organizationService.getOrganizationById(1, 1) } returns OrganizationResponse(organizationId = 1, name = "Test Org", contactInformation = "Test Contact", timezone = "UTC")

    val response = invitationService.generateInvitation(
      authContext = authContext,
      organizationId = 1,
      roleId = 1,
      expiresAt = Instant.parse("2026-11-06T10:30:00Z"),
    )

    assertEquals(Instant.parse("2026-11-06T10:30:00Z"), Instant.parse(response.expiresAt))
  }

  @Test
  fun `generate invitation records CREATE audit without token`() = runBlocking {
    val authContext = AuthContext(userId = 7, organizationId = 1, permissions = emptySet())
    coEvery { invitationDao.createInvitation(1, 1, any(), Instant.parse("2026-11-06T10:30:00Z"), "hi") } returns invitation(
      expiringAt = Instant.parse("2026-11-06T10:30:00Z"),
      note = "hi",
    )
    coEvery { roleService.getRoleById(1) } returns RoleResponse(roleId = 1, roleName = "Organizer", permissions = emptyList())
    coEvery { organizationService.getOrganizationById(1, 7) } returns OrganizationResponse(organizationId = 1, name = "Test Org", contactInformation = "Test Contact", timezone = "UTC")

    invitationService.generateInvitation(
      authContext = authContext,
      organizationId = 1,
      roleId = 1,
      expiresAt = Instant.parse("2026-11-06T10:30:00Z"),
      note = "hi",
    )

    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.INVITATION,
        entityId = 1,
        action = alphainterplanetary.teven.core.audit.AuditAction.CREATE,
        details = capture(details),
      )
    }
    assertEquals(1, details.captured["version"]?.jsonPrimitive?.int)
    assertEquals("Organizer", details.captured["roleName"]?.jsonPrimitive?.content)
    assertTrue(details.captured["hasNote"]?.jsonPrimitive?.boolean == true)
    assertFalse(details.captured.toString().contains("\"token\""))
  }

  @Test
  fun `delete invitation should soft revoke and record audit`() = runBlocking {
    val authContext = AuthContext(userId = 7, organizationId = 1, permissions = emptySet())
    coEvery { invitationDao.hasOrganizationId(1, 1) } returns true
    coEvery { invitationDao.getInvitationById(1) } returns invitation(expiringAt = Instant.parse("2026-11-06T12:00:00Z"))
    coEvery { invitationDao.revokeInvitation(1) } returns true

    val result = invitationService.deleteInvitation(1, authContext)

    assertEquals(DeleteInvitationStatus.SUCCESS, result)
    coVerify(exactly = 1) { invitationDao.revokeInvitation(1) }
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.INVITATION,
        entityId = 1,
        action = alphainterplanetary.teven.core.audit.AuditAction.REVOKE,
        details = any(),
      )
    }
  }

  @Test
  fun `delete invitation should be idempotent when already revoked`() = runBlocking {
    val authContext = AuthContext(userId = 7, organizationId = 1, permissions = emptySet())
    coEvery { invitationDao.hasOrganizationId(1, 1) } returns true
    coEvery { invitationDao.getInvitationById(1) } returns invitation(
      expiringAt = Instant.parse("2026-11-06T12:00:00Z"),
    ).copy(deletedAt = Instant.parse("2026-10-29T12:00:00Z"))

    val result = invitationService.deleteInvitation(1, authContext)

    assertEquals(DeleteInvitationStatus.SUCCESS, result)
    coVerify(exactly = 0) { invitationDao.revokeInvitation(any()) }
    coVerify(exactly = 0) { auditService.record(any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `accept invitation records ACCEPT audit for invitation`() = runBlocking {
    val inv = invitation(expiringAt = Instant.parse("2026-11-06T12:00:00Z"))
    coEvery { invitationDao.getInvitationByToken("token") } returns inv
    coEvery { organizationService.isOrganizationDisabled(1) } returns false
    coEvery { userService.getUserByUsername("newuser") } returns null
    coEvery { userService.getUserByEmail("new@example.com") } returns null
    coEvery { userService.createUserFromInvitation(any(), inv) } returns 42
    coEvery { invitationDao.markInvitationAsUsed("token", 42) } returns true

    val response = invitationService.acceptInvitation(
      AcceptInvitationRequest(
        token = "token",
        username = "newuser",
        password = "password",
        email = "new@example.com",
        displayName = "New User",
      ),
    )

    assertTrue(response.success)
    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.recordForActor(
        actorUserId = 42,
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.INVITATION,
        entityId = 1,
        action = alphainterplanetary.teven.core.audit.AuditAction.ACCEPT,
        details = capture(details),
      )
    }
    assertEquals(42, details.captured["usedByUserId"]?.jsonPrimitive?.int)
    assertFalse(details.captured.toString().contains("token"))
  }
}
