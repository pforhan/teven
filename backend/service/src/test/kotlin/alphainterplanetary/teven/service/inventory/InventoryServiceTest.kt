package alphainterplanetary.teven.service.inventory

import alphainterplanetary.teven.api.model.inventory.CreateInventoryItemRequest
import alphainterplanetary.teven.api.model.inventory.InventoryItemResponse
import alphainterplanetary.teven.api.model.inventory.UpdateInventoryItemRequest
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.data.inventory.InventoryDao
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

class InventoryServiceTest {

  private val inventoryDao: InventoryDao = mockk()
  private val auditService: AuditService = mockk(relaxed = true)
  private val inventoryService = InventoryService(inventoryDao, auditService)

  private val authContext = AuthContext(
    userId = 10,
    organizationId = 5,
    permissions = setOf(Permission.MANAGE_INVENTORY_ORGANIZATION),
  )

  private fun item(
    id: Int = 3,
    name: String = "Tent",
    description: String = "Large tent",
    quantity: Int = 2,
    deletedAt: String? = null,
  ): InventoryItemResponse = InventoryItemResponse(
    inventoryId = id,
    name = name,
    description = description,
    quantity = quantity,
    deletedAt = deletedAt,
    organization = OrganizationResponse(5, "Org", "contact", "UTC"),
  )

  @Test
  fun `createInventoryItem records CREATE audit`() = runBlocking {
    val created = item(id = 3, name = "Tent")
    coEvery { inventoryDao.createInventoryItem(any()) } returns created

    val result = inventoryService.createInventoryItem(
      authContext,
      CreateInventoryItemRequest(name = "Tent", description = "Large tent", quantity = 2, organizationId = 5),
    )

    assertEquals(3, result.inventoryId)
    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.INVENTORY_ITEM,
        entityId = 3,
        action = AuditAction.CREATE,
        details = capture(details),
      )
    }
    assertEquals(1, details.captured["version"]?.jsonPrimitive?.int)
    assertEquals("Tent", details.captured["name"]?.jsonPrimitive?.content)
  }

  @Test
  fun `updateInventoryItem records UPDATE audit with changed fields`() = runBlocking {
    val before = item(name = "Tent", quantity = 2)
    val after = item(name = "Tent", quantity = 5)
    coEvery { inventoryDao.getInventoryItemById(3, includeDeactivated = true) } returns before
    coEvery { inventoryDao.updateInventoryItem(3, any()) } returns after

    inventoryService.updateInventoryItem(authContext, 3, UpdateInventoryItemRequest(quantity = 5))

    val details = slot<JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.INVENTORY_ITEM,
        entityId = 3,
        action = AuditAction.UPDATE,
        details = capture(details),
      )
    }
    val changes = details.captured["changes"]!!.jsonObject
    assertEquals(2, changes["quantity"]!!.jsonObject["from"]?.jsonPrimitive?.int)
    assertEquals(5, changes["quantity"]!!.jsonObject["to"]?.jsonPrimitive?.int)
  }

  @Test
  fun `deactivateInventoryItem records DELETE audit`() = runBlocking {
    coEvery { inventoryDao.getInventoryItemById(3, includeDeactivated = true) } returns item()
    coEvery { inventoryDao.deactivateInventoryItem(3) } returns true

    val result = inventoryService.deactivateInventoryItem(authContext, 3)

    assertTrue(result)
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.INVENTORY_ITEM,
        entityId = 3,
        action = AuditAction.DELETE,
        details = any(),
      )
    }
  }

  @Test
  fun `restoreInventoryItem records RESTORE audit`() = runBlocking {
    coEvery { inventoryDao.getInventoryItemById(3, includeDeactivated = true) } returns item(deletedAt = "2026-01-01T00:00:00Z")
    coEvery { inventoryDao.restoreInventoryItem(3) } returns true
    coEvery { inventoryDao.getInventoryItemById(3, includeDeactivated = false) } returns item(deletedAt = null)

    val result = inventoryService.restoreInventoryItem(authContext, 3)

    assertEquals(3, result?.inventoryId)
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 5,
        entityType = AuditEntityType.INVENTORY_ITEM,
        entityId = 3,
        action = AuditAction.RESTORE,
        details = any(),
      )
    }
  }
}
