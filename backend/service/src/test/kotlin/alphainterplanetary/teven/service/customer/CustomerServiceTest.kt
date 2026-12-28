package alphainterplanetary.teven.service.customer

import alphainterplanetary.teven.api.model.customer.CreateCustomerRequest
import alphainterplanetary.teven.api.model.customer.CustomerResponse
import alphainterplanetary.teven.api.model.customer.UpdateCustomerRequest
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.customer.CustomerDao
import alphainterplanetary.teven.service.audit.AuditService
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

class CustomerServiceTest {

  private val customerDao: CustomerDao = mockk()
  private val auditService: AuditService = mockk(relaxed = true)
  private val customerService = CustomerService(customerDao, auditService)

  private val authContext = AuthContext(
    userId = 10,
    organizationId = 5,
    permissions = setOf(Permission.MANAGE_CUSTOMERS_ORGANIZATION),
  )

  private fun customer(
    id: Int = 7,
    name: String = "Acme",
    phone: String = "555-1111",
    address: String = "1 Main St",
    notes: String = "note",
    deletedAt: String? = null,
  ): CustomerResponse = CustomerResponse(
    customerId = id,
    name = name,
    phone = phone,
    address = address,
    notes = notes,
    deletedAt = deletedAt,
    organization = OrganizationResponse(5, "Org", "contact", "UTC"),
  )

  @Test
  fun `createCustomer records CREATE audit`() = runBlocking {
    val created = customer(id = 7, name = "Acme")
    coEvery { customerDao.createCustomer(any()) } returns created

    val result = customerService.createCustomer(
      authContext,
      CreateCustomerRequest(name = "Acme", phone = "555-1111", address = "1 Main St", notes = "note", organizationId = 5),
    )

    assertEquals(7, result.customerId)
    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.CUSTOMER,
        entityId = 7,
        action = AuditAction.CREATE,
        details = capture(details),
      )
    }
    assertEquals(1, details.captured["version"]?.jsonPrimitive?.int)
    assertEquals("Acme", details.captured["name"]?.jsonPrimitive?.content)
  }

  @Test
  fun `updateCustomer records UPDATE audit with changed fields`() = runBlocking {
    val before = customer(name = "Before", phone = "555-1111")
    val after = customer(name = "After", phone = "555-2222")
    coEvery { customerDao.getCustomerById(7, includeDeactivated = true) } returns before
    coEvery { customerDao.updateCustomer(7, any()) } returns after

    customerService.updateCustomer(
      authContext,
      7,
      UpdateCustomerRequest(name = "After", phone = "555-2222"),
    )

    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.CUSTOMER,
        entityId = 7,
        action = AuditAction.UPDATE,
        details = capture(details),
      )
    }
    val changes = details.captured["changes"]!!.jsonObject
    assertEquals("Before", changes["name"]!!.jsonObject["from"]?.jsonPrimitive?.content)
    assertEquals("After", changes["name"]!!.jsonObject["to"]?.jsonPrimitive?.content)
    assertEquals("555-2222", changes["phone"]!!.jsonObject["to"]?.jsonPrimitive?.content)
  }

  @Test
  fun `updateCustomer skips audit when nothing changed`() = runBlocking {
    val before = customer(name = "Same")
    val after = customer(name = "Same")
    coEvery { customerDao.getCustomerById(7, includeDeactivated = true) } returns before
    coEvery { customerDao.updateCustomer(7, any()) } returns after

    customerService.updateCustomer(authContext, 7, UpdateCustomerRequest(name = "Same"))

    coVerify(exactly = 0) { auditService.record(any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `deactivateCustomer records DELETE audit`() = runBlocking {
    coEvery { customerDao.getCustomerById(7, includeDeactivated = true) } returns customer()
    coEvery { customerDao.deactivateCustomer(7) } returns true

    val result = customerService.deactivateCustomer(authContext, 7)

    assertTrue(result)
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.CUSTOMER,
        entityId = 7,
        action = AuditAction.DELETE,
        details = any(),
      )
    }
  }

  @Test
  fun `restoreCustomer records RESTORE audit`() = runBlocking {
    coEvery { customerDao.getCustomerById(7, includeDeactivated = true) } returns customer(deletedAt = "2026-01-01T00:00:00Z")
    coEvery { customerDao.restoreCustomer(7) } returns true
    coEvery { customerDao.getCustomerById(7, includeDeactivated = false) } returns customer(deletedAt = null)

    val result = customerService.restoreCustomer(authContext, 7)

    assertEquals(7, result?.customerId)
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.CUSTOMER,
        entityId = 7,
        action = AuditAction.RESTORE,
        details = any(),
      )
    }
  }
}
