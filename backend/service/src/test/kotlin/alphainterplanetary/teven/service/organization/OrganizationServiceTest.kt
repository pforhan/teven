package alphainterplanetary.teven.service.organization

import alphainterplanetary.teven.api.model.auth.LoggedInContextResponse
import alphainterplanetary.teven.api.model.organization.CreateOrganizationRequest
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.api.model.organization.UpdateOrganizationRequest
import alphainterplanetary.teven.api.model.user.UserResponse
import alphainterplanetary.teven.core.BadRequestException
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.AuthorizationException
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.core.service.UserService
import alphainterplanetary.teven.data.organization.OrganizationDao
import alphainterplanetary.teven.service.audit.AuditService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OrganizationServiceTest {

  private val organizationDao: OrganizationDao = mockk()
  private val userService: UserService = mockk()
  private val auditService: AuditService = mockk(relaxed = true)
  private val organizationService = OrganizationService(organizationDao, userService, auditService)

  private fun authContext(
    permissions: Set<Permission> = setOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL),
    organizationId: Int = 1,
    userId: Int = 10,
  ) = AuthContext(userId = userId, organizationId = organizationId, permissions = permissions)

  private fun callerContext(
    permissions: List<Permission>,
    organizationId: Int = 1,
  ): LoggedInContextResponse {
    return LoggedInContextResponse(
      user = UserResponse(
        userId = 10,
        username = "caller",
        email = "caller@example.com",
        displayName = "Caller",
        roles = listOf("Organizer"),
        organization = OrganizationResponse(
          organizationId = organizationId,
          name = "Caller Org",
          contactInformation = "contact@example.com",
          timezone = "UTC",
        ),
      ),
      permissions = permissions.map { it.name },
    )
  }

  @Test
  fun `create organization keeps the submitted time zone`() = runBlocking {
    coEvery { organizationDao.createOrganization(any(), any()) } returns OrganizationResponse(
      organizationId = 1,
      name = "New Org",
      contactInformation = "contact@example.com",
      timezone = "America/New_York",
    )

    val result = organizationService.createOrganization(
      authContext = authContext(),
      request = CreateOrganizationRequest(
        name = "New Org",
        contactInformation = "contact@example.com",
        timezone = "America/New_York",
      ),
    )

    assertEquals("America/New_York", result.timezone)
    coVerify { organizationDao.createOrganization(any(), "America/New_York") }
  }

  @Test
  fun `create organization rejects an unknown time zone`() = runBlocking {
    coEvery { organizationDao.createOrganization(any(), any()) } throws BadRequestException("Unknown time zone: Mars/Olympus")

    val exception = runCatching {
      organizationService.createOrganization(
        authContext = authContext(),
        request = CreateOrganizationRequest(
          name = "New Org",
          contactInformation = "contact@example.com",
          timezone = "Mars/Olympus",
        ),
      )
    }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(BadRequestException::class.java, exception!!.javaClass)
  }

  @Test
  fun `update organization applies the submitted time zone`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(listOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL))
    coEvery { organizationDao.getOrganizationById(1, true) } returns OrganizationResponse(
      organizationId = 1,
      name = "New Org",
      contactInformation = "contact@example.com",
      timezone = "UTC",
    )
    coEvery { organizationDao.updateOrganization(any(), any()) } returns OrganizationResponse(
      organizationId = 1,
      name = "New Org",
      contactInformation = "contact@example.com",
      timezone = "Europe/Berlin",
    )

    val result = organizationService.updateOrganization(
      organizationId = 1,
      request = UpdateOrganizationRequest(
        name = "New Org",
        contactInformation = "contact@example.com",
        timezone = "Europe/Berlin",
      ),
      authContext = authContext(permissions = setOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL)),
    )

    assertEquals("Europe/Berlin", result?.timezone)
    coVerify {
      organizationDao.updateOrganization(
        1,
        UpdateOrganizationRequest(
          name = "New Org",
          contactInformation = "contact@example.com",
          timezone = "Europe/Berlin",
        ),
      )
    }
  }

  @Test
  fun `update organization rejects an unknown time zone`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(listOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL))

    val exception = runCatching {
      organizationService.updateOrganization(
        organizationId = 1,
        request = UpdateOrganizationRequest(
          name = "New Org",
          contactInformation = "contact@example.com",
          timezone = "Mars/Olympus",
        ),
        authContext = authContext(permissions = setOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL)),
      )
    }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(BadRequestException::class.java, exception!!.javaClass)
  }

  @Test
  fun `update organization allows an organization manager to update their own organization`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(listOf(Permission.MANAGE_ORGANIZATION))
    coEvery { organizationDao.getOrganizationById(1, true) } returns OrganizationResponse(
      organizationId = 1,
      name = "Caller Org",
      contactInformation = "contact@example.com",
      timezone = "UTC",
    )
    coEvery { organizationDao.updateOrganization(any(), any()) } returns OrganizationResponse(
      organizationId = 1,
      name = "New Org",
      contactInformation = "contact@example.com",
      timezone = "Europe/Berlin",
    )

    val result = organizationService.updateOrganization(
      organizationId = 1,
      request = UpdateOrganizationRequest(
        name = "New Org",
        contactInformation = "contact@example.com",
        timezone = "Europe/Berlin",
      ),
      authContext = authContext(permissions = setOf(Permission.MANAGE_ORGANIZATION), organizationId = 1),
    )

    assertEquals(1, result?.organizationId)
  }

  @Test
  fun `update organization rejects an organization manager updating another organization`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(listOf(Permission.MANAGE_ORGANIZATION), organizationId = 2)

    val exception = runCatching {
      organizationService.updateOrganization(
        organizationId = 1,
        request = UpdateOrganizationRequest(
          name = "New Org",
          contactInformation = "contact@example.com",
          timezone = "Europe/Berlin",
        ),
        authContext = authContext(permissions = setOf(Permission.MANAGE_ORGANIZATION), organizationId = 2),
      )
    }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(AuthorizationException::class.java, exception!!.javaClass)
  }

  @Test
  fun `update organization rejects a caller without the manage permission`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(emptyList())

    val exception = runCatching {
      organizationService.updateOrganization(
        organizationId = 1,
        request = UpdateOrganizationRequest(
          name = "New Org",
          contactInformation = "contact@example.com",
          timezone = "Europe/Berlin",
        ),
        authContext = authContext(permissions = emptySet()),
      )
    }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(AuthorizationException::class.java, exception!!.javaClass)
  }

  @Test
  fun `get organization allows an organization manager to read their own organization`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(listOf(Permission.MANAGE_ORGANIZATION))
    coEvery { organizationDao.getOrganizationById(1, false) } returns OrganizationResponse(
      organizationId = 1,
      name = "Caller Org",
      contactInformation = "contact@example.com",
      timezone = "UTC",
    )

    val result = organizationService.getOrganizationById(organizationId = 1, callerId = 10)

    assertNotNull(result)
  }

  @Test
  fun `get organization rejects an organization manager reading another organization`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(listOf(Permission.MANAGE_ORGANIZATION), organizationId = 2)

    val exception = runCatching {
      organizationService.getOrganizationById(organizationId = 1, callerId = 10)
    }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(AuthorizationException::class.java, exception!!.javaClass)
  }

  @Test
  fun `create organization records create audit`() = runBlocking {
    val created = OrganizationResponse(
      organizationId = 7,
      name = "New Org",
      contactInformation = "contact@example.com",
      timezone = "America/New_York",
    )
    coEvery { organizationDao.createOrganization(any(), any()) } returns created

    organizationService.createOrganization(
      authContext = authContext(),
      request = CreateOrganizationRequest(
        name = "New Org",
        contactInformation = "contact@example.com",
        timezone = "America/New_York",
      ),
    )

    coVerify(exactly = 1) {
      auditService.record(
        authContext = any(),
        organizationId = 7,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.ORGANIZATION,
        entityId = 7,
        action = alphainterplanetary.teven.core.audit.AuditAction.CREATE,
        details = any(),
      )
    }
  }

  @Test
  fun `update organization records update audit when fields change`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(listOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL))
    coEvery { organizationDao.getOrganizationById(1, true) } returns OrganizationResponse(
      organizationId = 1,
      name = "Old Org",
      contactInformation = "old@example.com",
      timezone = "UTC",
    )
    coEvery { organizationDao.updateOrganization(any(), any()) } returns OrganizationResponse(
      organizationId = 1,
      name = "New Org",
      contactInformation = "contact@example.com",
      timezone = "Europe/Berlin",
    )

    organizationService.updateOrganization(
      organizationId = 1,
      request = UpdateOrganizationRequest(
        name = "New Org",
        contactInformation = "contact@example.com",
        timezone = "Europe/Berlin",
      ),
      authContext = authContext(permissions = setOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL)),
    )

    coVerify(exactly = 1) {
      auditService.record(
        authContext = any(),
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.ORGANIZATION,
        entityId = 1,
        action = alphainterplanetary.teven.core.audit.AuditAction.UPDATE,
        details = any(),
      )
    }
  }

  @Test
  fun `delete organization records delete audit when disabled`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(listOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL), organizationId = 2)
    coEvery { organizationDao.getOrganizationById(1, true) } returns OrganizationResponse(
      organizationId = 1,
      name = "Acme",
      contactInformation = "contact@example.com",
      timezone = "UTC",
    )
    coEvery { organizationDao.deactivateOrganization(1) } returns true

    val result = organizationService.deleteOrganization(1, authContext(permissions = setOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL), organizationId = 2))

    assertTrue(result)
    coVerify(exactly = 1) {
      auditService.record(
        authContext = any(),
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.ORGANIZATION,
        entityId = 1,
        action = alphainterplanetary.teven.core.audit.AuditAction.DELETE,
        details = any(),
      )
    }
  }

  @Test
  fun `restore organization records restore audit`() = runBlocking {
    coEvery { userService.getUserContext(any()) } returns callerContext(listOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL), organizationId = 2)
    coEvery { organizationDao.getOrganizationById(1, true) } returns OrganizationResponse(
      organizationId = 1,
      name = "Acme",
      contactInformation = "contact@example.com",
      timezone = "UTC",
      deletedAt = "2026-01-01T00:00:00Z",
    )
    coEvery { organizationDao.restoreOrganization(1) } returns true
    coEvery { organizationDao.getOrganizationById(1, false) } returns OrganizationResponse(
      organizationId = 1,
      name = "Acme",
      contactInformation = "contact@example.com",
      timezone = "UTC",
    )

    val result = organizationService.restoreOrganization(1, authContext(permissions = setOf(Permission.MANAGE_ORGANIZATIONS_GLOBAL), organizationId = 2))

    assertNotNull(result)
    coVerify(exactly = 1) {
      auditService.record(
        authContext = any(),
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.ORGANIZATION,
        entityId = 1,
        action = alphainterplanetary.teven.core.audit.AuditAction.RESTORE,
        details = any(),
      )
    }
  }
}
