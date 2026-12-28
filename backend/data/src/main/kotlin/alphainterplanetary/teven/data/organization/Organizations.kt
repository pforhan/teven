package alphainterplanetary.teven.data.organization

import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

object Organizations : IntIdTable() {
  val name = varchar("name", 255).uniqueIndex()
  val contactInformation = varchar("contact_information", 255)
  val timezone = varchar("timezone", 64)
  val deletedAt = timestampWithTimeZone("deleted_at").nullable()
}
