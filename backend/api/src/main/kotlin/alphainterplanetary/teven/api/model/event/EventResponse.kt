package alphainterplanetary.teven.api.model.event

import alphainterplanetary.teven.api.model.customer.CustomerResponse
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import kotlinx.serialization.Serializable

@Serializable
data class EventResponse(
  val eventId: Int,
  val title: String,
  val startsAt: String,
  val timezone: String,
  val durationMinutes: Int,
  val location: String? = null,
  val latitude: Double? = null,
  val longitude: Double? = null,
  val formattedAddress: String? = null,
  val description: String? = null,
  val inventoryItems: List<EventInventoryItem>,
  val customer: CustomerResponse? = null,
  val rsvps: List<RsvpStatus>,
  val organization: OrganizationResponse,
  val openInvitation: Boolean = false,
  val openVisibility: Boolean = true,
  val numberOfStaffNeeded: Int = 0,
  val deletedAt: String? = null,
  val deletedByDisplayName: String? = null,
  val conflicts: List<EventConflictResponse> = emptyList(),
)

@Serializable
data class EventConflictResponse(
  val type: String,
  val inventoryId: Int? = null,
  val inventoryName: String? = null,
  val quantityRequested: Int? = null,
  val quantityAvailable: Int? = null,
  val quantityCommitted: Int? = null,
  val overlappingEventIds: List<Int> = emptyList(),
  val message: String,
)

@Serializable
data class RsvpStatus(
  val userId: Int,
  val displayName: String,
  val email: String,
  val availability: String, // accepted | declined | tentative | needs_action
  val invitingUserId: Int,
)
