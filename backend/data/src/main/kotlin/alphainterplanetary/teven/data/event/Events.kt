package alphainterplanetary.teven.data.event

import alphainterplanetary.teven.data.customer.Customers
import alphainterplanetary.teven.data.organization.Organizations
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

object Events : Table() {
  val id = integer("id").autoIncrement()
  val title = varchar("title", 255)
  val startsAt = timestampWithTimeZone("starts_at")
  val timezone = varchar("timezone", 64)
  val location = varchar("location", 255).nullable()
  val latitude = double("latitude").nullable()
  val longitude = double("longitude").nullable()
  val formattedAddress = varchar("formatted_address", 255).nullable()
  val description = text("description").nullable()
  val customerId = integer("customer_id").references(Customers.id).nullable()
  val organizationId = integer("organization_id").references(Organizations.id)
  val openInvitation = bool("open_invitation")
  val openVisibility = bool("open_visibility").default(true)
  val numberOfStaffNeeded = integer("number_of_staff_needed")
  val durationMinutes = integer("duration_minutes").default(120)
  val deletedAt = timestampWithTimeZone("deleted_at").nullable()

  override val primaryKey = PrimaryKey(id)
}