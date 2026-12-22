package alphainterplanetary.teven.service.audit

import alphainterplanetary.teven.core.BadRequestException
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.audit.AuditDao
import alphainterplanetary.teven.data.audit.AuditLogPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AuditServiceTest {

  private val auditDao: AuditDao = mockk()
  private val auditService = AuditService(auditDao)

  private fun authContext(organizationId: Int, permissions: Set<Permission>) =
    AuthContext(userId = 10, organizationId = organizationId, permissions = permissions)

  @Test
  fun `org-scoped viewer can list audit logs for own organization`() = runBlocking {
    coEvery {
      auditDao.list(
        organizationId = 5,
        entityType = null,
        entityId = null,
        action = null,
        limit = 25,
        offset = 0,
      )
    } returns AuditLogPage(items = emptyList(), total = 0, limit = 25, offset = 0)

    val result = auditService.list(
      authContext = authContext(5, setOf(Permission.VIEW_AUDIT_ORGANIZATION)),
      organizationId = null,
      entityType = null,
      entityId = null,
      action = null,
      limit = null,
      offset = null,
    )

    assertEquals(0, result.total)
    coVerify(exactly = 1) {
      auditDao.list(organizationId = 5, entityType = null, entityId = null, action = null, limit = 25, offset = 0)
    }
  }

  @Test
  fun `org-scoped viewer cannot list audit logs for another organization`() = runBlocking {
    val exception = runCatching {
      auditService.list(
        authContext = authContext(5, setOf(Permission.VIEW_AUDIT_ORGANIZATION)),
        organizationId = 9,
        entityType = null,
        entityId = null,
        action = null,
        limit = null,
        offset = null,
      )
    }.exceptionOrNull()

    assertNotNull(exception)
    assertTrue(exception is IllegalAccessException)
    coVerify(exactly = 0) { auditDao.list(any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `global viewer must specify organization`() = runBlocking {
    val exception = runCatching {
      auditService.list(
        authContext = authContext(5, setOf(Permission.VIEW_AUDIT_GLOBAL)),
        organizationId = null,
        entityType = null,
        entityId = null,
        action = null,
        limit = null,
        offset = null,
      )
    }.exceptionOrNull()

    assertNotNull(exception)
    assertEquals(BadRequestException::class.java, exception!!.javaClass)
  }

  @Test
  fun `global viewer can list another organization`() = runBlocking {
    coEvery {
      auditDao.list(
        organizationId = 9,
        entityType = AuditEntityType.INVITATION,
        entityId = 1,
        action = AuditAction.REVOKE,
        limit = 10,
        offset = 20,
      )
    } returns AuditLogPage(items = emptyList(), total = 0, limit = 10, offset = 20)

    val result = auditService.list(
      authContext = authContext(5, setOf(Permission.VIEW_AUDIT_GLOBAL)),
      organizationId = 9,
      entityType = AuditEntityType.INVITATION,
      entityId = 1,
      action = AuditAction.REVOKE,
      limit = 10,
      offset = 20,
    )

    assertEquals(10, result.limit)
    coVerify(exactly = 1) {
      auditDao.list(
        organizationId = 9,
        entityType = AuditEntityType.INVITATION,
        entityId = 1,
        action = AuditAction.REVOKE,
        limit = 10,
        offset = 20,
      )
    }
  }

  @Test
  fun `list clamps limit to maximum`() = runBlocking {
    coEvery { auditDao.list(any(), any(), any(), any(), any(), any()) } returns
      AuditLogPage(items = emptyList(), total = 0, limit = 100, offset = 0)

    auditService.list(
      authContext = authContext(5, setOf(Permission.VIEW_AUDIT_GLOBAL)),
      organizationId = 5,
      entityType = null,
      entityId = null,
      action = null,
      limit = 999,
      offset = -1,
    )

    coVerify(exactly = 1) {
      auditDao.list(organizationId = 5, entityType = null, entityId = null, action = null, limit = 100, offset = 0)
    }
  }
}
