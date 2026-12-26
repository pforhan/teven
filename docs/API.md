## Teven Service APIs

This document outlines the API endpoints for the Teven service, including their purpose, authentication requirements, and the expected request/response data structures. Data structures are presented using Kotlin pseudocode for conciseness.

### Base API Response

All API responses will follow a consistent structure to ensure predictable handling of successes and failures.

```kotlin
data class ApiResponse<T>(
  val success: Boolean, 
  val data: T?, 
  val error: ApiError?
)
```

```kotlin
data class ApiError(
  val message: String, 
  val details: String?
)
```

```kotlin
data class PaginatedResponse<T>(
  val items: List<T>, 
  val total: Long, 
  val offset: Long, 
  val limit: Int
)
```

*   `success`: A boolean indicating if the request was successful.
*   `data`: The payload of the response. For successful requests, this will contain the requested data. For failed requests, this will be `null`.
*   `error`: An object containing error details. For successful requests, this will be `null`.
*   `PaginatedResponse`: A standard structure for paginated lists of data.

---

### Common Search, Sort, and Pagination Parameters

Many `GET` list endpoints support the following optional query parameters:

*   `limit` (optional, integer): The maximum number of items to return. Defaults to 10 or 1000 depending on the endpoint.
*   `offset` (optional, integer): The number of items to skip. Defaults to 0.
*   `search` (optional, string): A search filter applied to relevant fields (e.g., name, title, description).
*   `sortBy` (optional, string): The field to sort by. Supported fields vary by endpoint.
*   `sortOrder` (optional, string, `asc` or `desc`): The sort order. Defaults to `asc`.

---

### Date, time, and time zone formats

*   **Instant (`startsAt`)**: An ISO 8601 date-time **with an explicit UTC offset** (for example, `2026-03-04T08:00:00Z` or `2026-03-04T10:00:00+02:00`). A naive timestamp with no offset is rejected with **400**.
*   **Time zone (`timezone`)**: An IANA time zone identifier (for example, `America/New_York`, `Europe/Berlin`, `UTC`). An unknown zone is rejected with **400**.
*   **Local date**: A calendar date in `YYYY-MM-DD` form, interpreted in a time zone supplied alongside it (never inferred from the server clock). A calendar day is a day and does not carry a zone of its own.

---

**Authentication:**
Most API endpoints in Teven will require authentication. We will use JSON Web Tokens (JWT) for authentication. The JWT will be included in the `Authorization` header of the HTTP request in the format: `Bearer <token>`. Endpoints not requiring authentication are explicitly marked.

### I. Authentication and Authorization API

* `POST /api/users/register`: Register a new user.
    * Authentication: Not required.
    * Request:
        ```kotlin
        data class CreateUserRequest(
          val username: String, 
          val password: String, 
          val email: String, 
          val displayName: String, 
          val roles: List<String> = emptyList(), 
          val organizationId: Int, 
          val staffDetails: UpdateStaffDetails?
        )
        ```
    * Response:
        ```kotlin
        data class UserResponse(
          val userId: Int, 
          val username: String, 
          val email: String, 
          val displayName: String, 
          val roles: List<String>, 
          val staffDetails: StaffDetails?, 
          val organization: OrganizationResponse, 
          val deletedAt: String?
        )
        ```

* `POST /api/users/login`: Authenticate a user and return a token.
    * Authentication: Not required.
    * Request:
        ```kotlin
        data class LoginRequest(
          val username: String, 
          val password: String
        )
        ```
    * Response:
        ```kotlin
        data class LoginResponse(
          val token: String, 
          val user: UserResponse
        )
        ```

* `GET /api/users/{user_id}`: Retrieve user details.
    * Authentication: Required.
    * Permissions: `MANAGE_USERS_SELF` to view your own profile, `VIEW_USERS_ORGANIZATION` to view others in your org, or `VIEW_USERS_GLOBAL` to view anyone.
    * Response:
        ```kotlin
        data class UserResponse(
          val userId: Int, 
          val username: String, 
          val email: String, 
          val displayName: String, 
          val roles: List<String>, 
          val staffDetails: StaffDetails?, 
          val organization: OrganizationResponse, 
          val deletedAt: String?
        )
        ```

* `GET /api/users`: Retrieve all users.
    * Authentication: Required.
    * Permissions: `VIEW_USERS_ORGANIZATION` to view users in your org, or `VIEW_USERS_GLOBAL` to view all users.
    * Query Parameters:
        * See [Common Search, Sort, and Pagination Parameters](#common-search-sort-and-pagination-parameters)
        * `organizationId` (optional, integer): Filter users by organization. Requires `VIEW_USERS_GLOBAL` permission.
    * Response: `PaginatedResponse<UserResponse>`

* `PUT /api/users/{user_id}`: Update user details.
    * Authentication: Required.
    * Permissions: `MANAGE_USERS_SELF` to edit your own profile, `MANAGE_USERS_ORGANIZATION` to edit others in your org, or `MANAGE_USERS_GLOBAL` to edit anyone.
    * Request:
        ```kotlin
        data class UpdateUserRequest(
          val email: String?, 
          val displayName: String?, 
          val roles: List<String>?, 
          val staffDetails: UpdateStaffDetails?, 
          val organizationId: Int?
        )
        ```
    * Response:
        ```kotlin
        data class UserResponse(
          val userId: Int, 
          val username: String, 
          val email: String, 
          val displayName: String, 
          val roles: List<String>, 
          val staffDetails: StaffDetails?, 
          val organization: OrganizationResponse, 
          val deletedAt: String?
        )
        ```

* `GET /api/users/context`: Retrieve context data for the logged-in user.
    * Authentication: Required.
    * Response:
        ```kotlin
        data class LoggedInContextResponse(
          val user: UserResponse, 
          val permissions: List<String>
        )
        ```

---

### II. Invitation API

* `POST /api/invitations`: Create a new invitation.
    * Authentication: Required.
    * Permissions: `MANAGE_INVITATIONS_ORGANIZATION` or `MANAGE_INVITATIONS_GLOBAL`.
    * Organization scope: callers with `MANAGE_INVITATIONS_GLOBAL` may create an invitation for any organization by specifying `organizationId`. Callers without it may create invitations only for their own organization; if `organizationId` is provided, it must match their own organization, and when omitted the server uses the caller's organization.
    * Request:
        ```kotlin
        data class CreateInvitationRequest(
          val roleId: Int, 
          val expiresAt: String?, 
          val organizationId: Int?, 
          val note: String?
        )
        ```
        * `expiresAt`, when provided, is an ISO 8601 instant with an explicit UTC offset. A malformed value is rejected with **400**.
    * Response:
        ```kotlin
        data class InvitationResponse(
          val invitationId: Int, 
          val organizationId: Int, 
          val organizationName: String, 
          val roleId: Int, 
          val roleName: String, 
          val token: String, 
          val expiresAt: String, 
          val usedByUserId: Int?, 
          val createdAt: String, 
          val note: String?
        )
        ```
        * `expiresAt` and `createdAt` are ISO 8601 instants with an explicit UTC offset.

* `GET /api/invitations`: Retrieve all unused invitations for the user's organization.
    * Authentication: Required.
    * Permissions: `MANAGE_INVITATIONS_ORGANIZATION` or `MANAGE_INVITATIONS_GLOBAL`.
    * Query parameters:
        * `sortBy` (optional, string): Field to sort by. Supported values include `organization`, `role`, `expiresAt`, and `createdAt`.
        * `sortOrder` (optional, string, `asc` or `desc`): Sort order. Defaults to `desc` by creation time when `sortBy` is omitted.
    * Response: `List<InvitationResponse>`

* `GET /api/invitations/validate?token={token}`: Validates an invitation token.
    * Authentication: Not required.
    * Response:
        ```kotlin
        data class ValidateInvitationResponse(
          val organizationId: Int, 
          val organizationName: String, 
          val roleName: String, 
          val note: String?
        )
        ```

* `POST /api/invitations/accept`: Accept an invitation and create a new user account.
    * Authentication: Not required.
    * Request:
        ```kotlin
        data class AcceptInvitationRequest(
          val token: String, 
          val username: String, 
          val password: String, 
          val email: String, 
          val displayName: String
        )
        ```
    * Response:
        <!-- DATA_MODEL_AcceptInvitationResponse -->

* `DELETE /api/invitations/{invitationId}`: Deletes an unused invitation.
    * Authentication: Required.
    * Permissions: `MANAGE_INVITATIONS_ORGANIZATION` or `MANAGE_INVITATIONS_GLOBAL`.
    * Response: `204 No Content`

---

### III. Event API

* `POST /api/events`: Create a new event.
    * Authentication: Required.
    * Permissions: `MANAGE_EVENTS_ORGANIZATION`
    * Request:
        ```kotlin
        data class CreateEventRequest(
          val title: String, 
          val durationMinutes: Int, 
          val inventoryItems: List<EventInventoryItem>, 
          val staffInvites: StaffInviteDetails, 
          val organizationId: Int, 
          val startsAt: String, 
          val timezone: String, 
          val location: String?, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val description: String?, 
          val customerId: Int?, 
          val openVisibility: Boolean = true
        )
        ```
        * `startsAt` is an ISO 8601 instant with an explicit UTC offset, and `timezone` is the IANA zone of the event's wall clock. A naive `startsAt` (no offset) or an unknown `timezone` is rejected with **400**.
    * Response:
        ```kotlin
        data class EventResponse(
          val eventId: Int, 
          val title: String, 
          val startsAt: String, 
          val timezone: String, 
          val durationMinutes: Int, 
          val location: String?, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val description: String?, 
          val inventoryItems: List<EventInventoryItem>, 
          val customer: CustomerResponse?, 
          val rsvps: List<RsvpStatus>, 
          val organization: OrganizationResponse, 
          val openInvitation: Boolean = false, 
          val openVisibility: Boolean = true, 
          val numberOfStaffNeeded: Int = 0, 
          val deletedAt: String?, 
          val deletedByDisplayName: String?, 
          val conflicts: List<EventConflictResponse> = emptyList()
        )
        ```

* `GET /api/events`: Retrieve all events.
    * Authentication: Required.
    * Permissions: `VIEW_EVENTS_ORGANIZATION`
    * Query Parameters:
        * See [Common Search, Sort, and Pagination Parameters](#common-search-sort-and-pagination-parameters)
        * `sortBy` (optional, string): Field to sort by. Supported values are `startsAt` (start time) and `title`. Defaults to start time.
        * `sortOrder` (optional, string, `asc` or `desc`): Sort order for `sortBy`. Defaults to `asc` (earliest first when sorting by start time).
        * `startDate` (optional, string, `YYYY-MM-DD`): Start of the date window, as a local calendar date.
        * `endDate` (optional, string, `YYYY-MM-DD`): End of the date window, as a local calendar date.
        * `timezone` (optional, string, IANA zone id): The time zone `startDate` and `endDate` are interpreted in. The server converts the window into an instant range (upper bound exclusive). When absent, the caller's organization time zone is used, falling back to UTC when there is no organization scope.
        * `organizationId` (optional, integer): Filter events by organization. Requires `VIEW_EVENTS_GLOBAL` (if not your own org).
    * Response: `PaginatedResponse<EventResponse>`

* `GET /api/events/{eventId}`: Retrieve a specific event.
    * Authentication: Required.
    * Permissions: `VIEW_EVENTS_ORGANIZATION`
    * Response:
        ```kotlin
        data class EventResponse(
          val eventId: Int, 
          val title: String, 
          val startsAt: String, 
          val timezone: String, 
          val durationMinutes: Int, 
          val location: String?, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val description: String?, 
          val inventoryItems: List<EventInventoryItem>, 
          val customer: CustomerResponse?, 
          val rsvps: List<RsvpStatus>, 
          val organization: OrganizationResponse, 
          val openInvitation: Boolean = false, 
          val openVisibility: Boolean = true, 
          val numberOfStaffNeeded: Int = 0, 
          val deletedAt: String?, 
          val deletedByDisplayName: String?, 
          val conflicts: List<EventConflictResponse> = emptyList()
        )
        ```

* `PUT /api/events/{eventId}`: Update an event.
    * Authentication: Required.
    * Permissions: `MANAGE_EVENTS_ORGANIZATION`
    * Request:
        ```kotlin
        data class UpdateEventRequest(
          val title: String?, 
          val durationMinutes: Int?, 
          val location: String?, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val description: String?, 
          val inventoryItems: List<EventInventoryItem>?, 
          val customerId: Int?, 
          val staffInvites: StaffInviteDetails?, 
          val organizationId: Int?, 
          val startsAt: String?, 
          val timezone: String?, 
          val openVisibility: Boolean?
        )
        ```
        * When updating the start time, send `startsAt` and `timezone` together. `startsAt` must carry an explicit UTC offset and `timezone` must be an IANA zone id; a naive `startsAt` or an unknown `timezone` is rejected with **400**.
    * Response:
        ```kotlin
        data class EventResponse(
          val eventId: Int, 
          val title: String, 
          val startsAt: String, 
          val timezone: String, 
          val durationMinutes: Int, 
          val location: String?, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val description: String?, 
          val inventoryItems: List<EventInventoryItem>, 
          val customer: CustomerResponse?, 
          val rsvps: List<RsvpStatus>, 
          val organization: OrganizationResponse, 
          val openInvitation: Boolean = false, 
          val openVisibility: Boolean = true, 
          val numberOfStaffNeeded: Int = 0, 
          val deletedAt: String?, 
          val deletedByDisplayName: String?, 
          val conflicts: List<EventConflictResponse> = emptyList()
        )
        ```

* `DELETE /api/events/{eventId}`: Delete an event.
    * Authentication: Required.
    * Permissions: `MANAGE_EVENTS_ORGANIZATION`
    * Response: `204 No Content`

* `GET /api/events/rsvps/requested`: Retrieve events where the current user has a requested RSVP.
    * Authentication: Required.
    * Permissions: `VIEW_EVENTS_ORGANIZATION` or `VIEW_EVENTS_GLOBAL`.
    * Response: `List<EventResponse>`

* `POST /api/events/{eventId}/rsvp`: RSVP to an event.
    * Authentication: Required.
    * Permissions: `ASSIGN_TO_EVENTS_SELF`. The caller must be in the same organization as the event, and may RSVP only when the event has `openInvitation`, the caller already has an RSVP row, or the caller can manage the event in scope. `openVisibility` allows viewing but does not by itself allow self-RSVP. Invisible events return **404**.
    * Request:
        ```kotlin
        data class RsvpRequest(
          val availability: String
        )
        ```
        * `availability` must be one of `accepted`, `declined`, `tentative`, or `needs_action`.
    * Response:
        ```kotlin
        data class EventResponse(
          val eventId: Int, 
          val title: String, 
          val startsAt: String, 
          val timezone: String, 
          val durationMinutes: Int, 
          val location: String?, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val description: String?, 
          val inventoryItems: List<EventInventoryItem>, 
          val customer: CustomerResponse?, 
          val rsvps: List<RsvpStatus>, 
          val organization: OrganizationResponse, 
          val openInvitation: Boolean = false, 
          val openVisibility: Boolean = true, 
          val numberOfStaffNeeded: Int = 0, 
          val deletedAt: String?, 
          val deletedByDisplayName: String?, 
          val conflicts: List<EventConflictResponse> = emptyList()
        )
        ```

---

### IV. Customer API

* `GET /api/customers`: Retrieve all customers.
    * Authentication: Required.
    * Permissions: `VIEW_CUSTOMERS_ORGANIZATION`
    * Query Parameters:
        * See [Common Search, Sort, and Pagination Parameters](#common-search-sort-and-pagination-parameters)
        * `organizationId` (optional, integer): Filter customers by organization. Requires `VIEW_CUSTOMERS_GLOBAL` permission.
    * Response: `PaginatedResponse<CustomerResponse>`

* `GET /api/customers/{customerId}`: Retrieve a specific customer.
    * Authentication: Required.
    * Permissions: `VIEW_CUSTOMERS_ORGANIZATION`
    * Response:
        ```kotlin
        data class CustomerResponse(
          val customerId: Int, 
          val name: String, 
          val phone: String, 
          val address: String, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val notes: String, 
          val deletedAt: String?, 
          val organization: OrganizationResponse
        )
        ```

* `POST /api/customers`: Create a new customer.
    * Authentication: Required.
    * Permissions: `MANAGE_CUSTOMERS_ORGANIZATION`
    * Request:
        ```kotlin
        data class CreateCustomerRequest(
          val name: String, 
          val phone: String, 
          val address: String, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val notes: String, 
          val organizationId: Int?
        )
        ```
    * Response:
        ```kotlin
        data class CustomerResponse(
          val customerId: Int, 
          val name: String, 
          val phone: String, 
          val address: String, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val notes: String, 
          val deletedAt: String?, 
          val organization: OrganizationResponse
        )
        ```

* `PUT /api/customers/{customerId}`: Update a customer.
    * Authentication: Required.
    * Permissions: `MANAGE_CUSTOMERS_ORGANIZATION`
    * Request:
        ```kotlin
        data class UpdateCustomerRequest(
          val name: String?, 
          val phone: String?, 
          val address: String?, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val notes: String?, 
          val organizationId: Int?
        )
        ```
    * Response:
        ```kotlin
        data class CustomerResponse(
          val customerId: Int, 
          val name: String, 
          val phone: String, 
          val address: String, 
          val latitude: Double?, 
          val longitude: Double?, 
          val formattedAddress: String?, 
          val notes: String, 
          val deletedAt: String?, 
          val organization: OrganizationResponse
        )
        ```

* `DELETE /api/customers/{customerId}`: Delete a customer.
    * Authentication: Required.
    * Permissions: `MANAGE_CUSTOMERS_ORGANIZATION`
    * Response: `204 No Content`

---

### V. Inventory API

* `GET /api/inventory`: Retrieve all inventory items.
    * Authentication: Required.
    * Permissions: `VIEW_INVENTORY_ORGANIZATION`
    * Query Parameters:
        * See [Common Search, Sort, and Pagination Parameters](#common-search-sort-and-pagination-parameters)
        * `organizationId` (optional, integer): Filter inventory items by organization. Requires `VIEW_INVENTORY_GLOBAL` permission.
    * Response: `PaginatedResponse<InventoryItemResponse>`

* `GET /api/inventory/{inventoryId}`: Retrieve a specific inventory item.
    * Authentication: Required.
    * Permissions: `VIEW_INVENTORY_ORGANIZATION`
    * Response:
        ```kotlin
        data class InventoryItemResponse(
          val inventoryId: Int, 
          val name: String, 
          val description: String, 
          val quantity: Int, 
          val eventCount: Int = 0, 
          val events: List<EventSummaryResponse> = emptyList(), 
          val deletedAt: String?, 
          val organization: OrganizationResponse
        )
        ```

* `POST /api/inventory`: Create a new inventory item.
    * Authentication: Required.
    * Permissions: `MANAGE_INVENTORY_ORGANIZATION`
    * Request:
        ```kotlin
        data class CreateInventoryItemRequest(
          val name: String, 
          val description: String, 
          val quantity: Int, 
          val organizationId: Int?
        )
        ```
    * Response:
        ```kotlin
        data class InventoryItemResponse(
          val inventoryId: Int, 
          val name: String, 
          val description: String, 
          val quantity: Int, 
          val eventCount: Int = 0, 
          val events: List<EventSummaryResponse> = emptyList(), 
          val deletedAt: String?, 
          val organization: OrganizationResponse
        )
        ```

* `PUT /api/inventory/{inventoryId}`: Update an inventory item.
    * Authentication: Required.
    * Permissions: `MANAGE_INVENTORY_ORGANIZATION`
    * Request:
        ```kotlin
        data class UpdateInventoryItemRequest(
          val name: String?, 
          val description: String?, 
          val quantity: Int?, 
          val organizationId: Int?
        )
        ```
    * Response:
        ```kotlin
        data class InventoryItemResponse(
          val inventoryId: Int, 
          val name: String, 
          val description: String, 
          val quantity: Int, 
          val eventCount: Int = 0, 
          val events: List<EventSummaryResponse> = emptyList(), 
          val deletedAt: String?, 
          val organization: OrganizationResponse
        )
        ```

* `DELETE /api/inventory/{inventoryId}`: Delete an inventory item.
    * Authentication: Required.
    * Permissions: `MANAGE_INVENTORY_ORGANIZATION`
    * Response: `204 No Content`

* `POST /api/inventory/{inventoryId}/usage`: Track inventory item usage.
    * Authentication: Required.
    * Permissions: `MANAGE_INVENTORY_ORGANIZATION`
    * Request:
        ```kotlin
        data class TrackInventoryUsageRequest(
          val eventId: Int, 
          val quantity: Int
        )
        ```
    * Response:
        ```kotlin
        data class InventoryItemResponse(
          val inventoryId: Int, 
          val name: String, 
          val description: String, 
          val quantity: Int, 
          val eventCount: Int = 0, 
          val events: List<EventSummaryResponse> = emptyList(), 
          val deletedAt: String?, 
          val organization: OrganizationResponse
        )
        ```

---

### VI. Report API

* `POST /api/reports/staff_hours`: Generate a report of staff hours worked within a date range.
    * Authentication: Required.
    * Permissions: `VIEW_REPORTS_ORGANIZATION`
    * Request:
        ```kotlin
        data class StaffHoursReportRequest(
          val organizationId: Int, 
          val startDate: String, 
          val endDate: String, 
          val timezone: String
        )
        ```
    * Response: `List<StaffHoursReportResponse>`

* `GET /api/reports/inventory_usage`: Generate a report of inventory usage frequency.
    * Authentication: Required.
    * Permissions: `VIEW_REPORTS_ORGANIZATION`
    * Response: `List<InventoryUsageReportResponse>`

---

### VII. Role Management API

Role definitions are seed-managed and role-definition management/user-role assignment management endpoints are not exposed in the webapp.

* `GET /api/roles`: Retrieve all roles.
    * Authentication: Required.
    * Permissions: none (ungated read-only listing for selection flows).
    * Response: `List<RoleResponse>`

* `GET /api/roles/{roleId}`: Get a role by ID.
    * Authentication: Required.
    * Permissions: none (ungated read-only lookup).
    * Response:
        ```kotlin
        data class RoleResponse(
          val roleId: Int, 
          val roleName: String, 
          val permissions: List<String>
        )
        ```

---

### VIII. Organization Management API (SuperAdmin Only)

* `POST /api/organizations`: Create a new organization.
    * Authentication: Required.
    * Permissions: `MANAGE_ORGANIZATIONS_GLOBAL`
    * Request:
        ```kotlin
        data class CreateOrganizationRequest(
          val name: String, 
          val contactInformation: String, 
          val timezone: String
        )
        ```
    * Response:
        ```kotlin
        data class OrganizationResponse(
          val organizationId: Int, 
          val name: String, 
          val contactInformation: String, 
          val timezone: String
        )
        ```

* `GET /api/organizations`: Retrieve all organizations.
    * Authentication: Required.
    * Permissions: `VIEW_ORGANIZATIONS_GLOBAL`
    * Query Parameters:
        * See [Common Search, Sort, and Pagination Parameters](#common-search-sort-and-pagination-parameters)
    * Response: `PaginatedResponse<OrganizationResponse>`

* `GET /api/organizations/{organizationId}`: Retrieve a specific organization.
    * Authentication: Required.
    * Permissions: `VIEW_ORGANIZATIONS_GLOBAL`
    * Response:
        ```kotlin
        data class OrganizationResponse(
          val organizationId: Int, 
          val name: String, 
          val contactInformation: String, 
          val timezone: String
        )
        ```

* `PUT /api/organizations/{organizationId}`: Update an organization.
    * Authentication: Required.
    * Permissions: `MANAGE_ORGANIZATIONS_GLOBAL`
    * Request:
        ```kotlin
        data class UpdateOrganizationRequest(
          val name: String?, 
          val contactInformation: String?, 
          val timezone: String
        )
        ```
    * Response:
        ```kotlin
        data class OrganizationResponse(
          val organizationId: Int, 
          val name: String, 
          val contactInformation: String, 
          val timezone: String
        )
        ```

* `DELETE /api/organizations/{organizationId}`: Delete an organization.
    * Authentication: Required.
    * Permissions: `MANAGE_ORGANIZATIONS_GLOBAL`
    * Response: `204 No Content`

---

### Data Models

```kotlin
data class AcceptInvitationRequest(
  val token: String, 
  val username: String, 
  val password: String, 
  val email: String, 
  val displayName: String
)

data class ApiError(
  val message: String, 
  val details: String?
)

data class ApiResponse<T>(
  val success: Boolean, 
  val data: T?, 
  val error: ApiError?
)

data class AuditLogEntryResponse(
  val id: Int, 
  val actorUserId: Int?, 
  val actorDisplayName: String?, 
  val actorUsername: String?, 
  val actorDeleted: Boolean = false, 
  val organizationId: Int?, 
  val entityType: String, 
  val entityId: Int, 
  val action: String, 
  val details: String?, 
  val createdAt: String
)

data class CreateCustomerRequest(
  val name: String, 
  val phone: String, 
  val address: String, 
  val latitude: Double?, 
  val longitude: Double?, 
  val formattedAddress: String?, 
  val notes: String, 
  val organizationId: Int?
)

data class CreateEventRequest(
  val title: String, 
  val durationMinutes: Int, 
  val inventoryItems: List<EventInventoryItem>, 
  val staffInvites: StaffInviteDetails, 
  val organizationId: Int, 
  val startsAt: String, 
  val timezone: String, 
  val location: String?, 
  val latitude: Double?, 
  val longitude: Double?, 
  val formattedAddress: String?, 
  val description: String?, 
  val customerId: Int?, 
  val openVisibility: Boolean = true
)

data class CreateInventoryItemRequest(
  val name: String, 
  val description: String, 
  val quantity: Int, 
  val organizationId: Int?
)

data class CreateInvitationRequest(
  val roleId: Int, 
  val expiresAt: String?, 
  val organizationId: Int?, 
  val note: String?
)

data class CreateOrganizationRequest(
  val name: String, 
  val contactInformation: String, 
  val timezone: String
)

data class CreateRoleRequest(
  val roleName: String, 
  val permissions: List<String>
)

data class CreateUserRequest(
  val username: String, 
  val password: String, 
  val email: String, 
  val displayName: String, 
  val roles: List<String> = emptyList(), 
  val organizationId: Int, 
  val staffDetails: UpdateStaffDetails?
)

data class CustomerResponse(
  val customerId: Int, 
  val name: String, 
  val phone: String, 
  val address: String, 
  val latitude: Double?, 
  val longitude: Double?, 
  val formattedAddress: String?, 
  val notes: String, 
  val deletedAt: String?, 
  val organization: OrganizationResponse
)

data class EventConflictResponse(
  val type: String, 
  val inventoryId: Int?, 
  val inventoryName: String?, 
  val quantityRequested: Int?, 
  val quantityAvailable: Int?, 
  val quantityCommitted: Int?, 
  val overlappingEventIds: List<Int> = emptyList(), 
  val message: String
)

data class EventInventoryItem(
  val inventoryId: Int, 
  val itemName: String, 
  val quantity: Int
)

data class EventResponse(
  val eventId: Int, 
  val title: String, 
  val startsAt: String, 
  val timezone: String, 
  val durationMinutes: Int, 
  val location: String?, 
  val latitude: Double?, 
  val longitude: Double?, 
  val formattedAddress: String?, 
  val description: String?, 
  val inventoryItems: List<EventInventoryItem>, 
  val customer: CustomerResponse?, 
  val rsvps: List<RsvpStatus>, 
  val organization: OrganizationResponse, 
  val openInvitation: Boolean = false, 
  val openVisibility: Boolean = true, 
  val numberOfStaffNeeded: Int = 0, 
  val deletedAt: String?, 
  val deletedByDisplayName: String?, 
  val conflicts: List<EventConflictResponse> = emptyList()
)

data class EventSummaryResponse(
  val eventId: Int, 
  val title: String, 
  val quantity: Int
)

data class GeoLocation(
  val latitude: Double, 
  val longitude: Double, 
  val formattedAddress: String?
)

data class InventoryItemResponse(
  val inventoryId: Int, 
  val name: String, 
  val description: String, 
  val quantity: Int, 
  val eventCount: Int = 0, 
  val events: List<EventSummaryResponse> = emptyList(), 
  val deletedAt: String?, 
  val organization: OrganizationResponse
)

data class InventoryUsageReportResponse(
  val inventoryId: Int, 
  val name: String, 
  val usageCount: Int
)

data class InvitationResponse(
  val invitationId: Int, 
  val organizationId: Int, 
  val organizationName: String, 
  val roleId: Int, 
  val roleName: String, 
  val token: String, 
  val expiresAt: String, 
  val usedByUserId: Int?, 
  val createdAt: String, 
  val note: String?
)

data class LoggedInContextResponse(
  val user: UserResponse, 
  val permissions: List<String>
)

data class LoginRequest(
  val username: String, 
  val password: String
)

data class LoginResponse(
  val token: String, 
  val user: UserResponse
)

data class MessageResponse(
  val message: String
)

data class OrganizationResponse(
  val organizationId: Int, 
  val name: String, 
  val contactInformation: String, 
  val timezone: String
)

data class PaginatedResponse<T>(
  val items: List<T>, 
  val total: Long, 
  val offset: Long, 
  val limit: Int
)

data class RoleResponse(
  val roleId: Int, 
  val roleName: String, 
  val permissions: List<String>
)

data class RsvpRequest(
  val availability: String
)

data class RsvpStatus(
  val userId: Int, 
  val displayName: String, 
  val email: String, 
  val availability: String, 
  val invitingUserId: Int
)

data class StaffDetails(
  val contactInformation: String, 
  val skills: List<String>, 
  val hoursWorked: Int, 
  val phoneNumber: String, 
  val dateOfBirth: String
)

data class StaffHoursReportRequest(
  val organizationId: Int, 
  val startDate: String, 
  val endDate: String, 
  val timezone: String
)

data class StaffHoursReportResponse(
  val userId: Int, 
  val username: String, 
  val displayName: String, 
  val totalHoursWorked: Int
)

data class StaffInviteDetails(
  val specificStaffIds: List<Int>?, 
  val openInvitation: Boolean = false, 
  val numberOfStaffNeeded: Int
)

data class StatusResponse(
  val status: String
)

data class TrackInventoryUsageRequest(
  val eventId: Int, 
  val quantity: Int
)

data class UpdateCustomerRequest(
  val name: String?, 
  val phone: String?, 
  val address: String?, 
  val latitude: Double?, 
  val longitude: Double?, 
  val formattedAddress: String?, 
  val notes: String?, 
  val organizationId: Int?
)

data class UpdateEventRequest(
  val title: String?, 
  val durationMinutes: Int?, 
  val location: String?, 
  val latitude: Double?, 
  val longitude: Double?, 
  val formattedAddress: String?, 
  val description: String?, 
  val inventoryItems: List<EventInventoryItem>?, 
  val customerId: Int?, 
  val staffInvites: StaffInviteDetails?, 
  val organizationId: Int?, 
  val startsAt: String?, 
  val timezone: String?, 
  val openVisibility: Boolean?
)

data class UpdateInventoryItemRequest(
  val name: String?, 
  val description: String?, 
  val quantity: Int?, 
  val organizationId: Int?
)

data class UpdateOrganizationRequest(
  val name: String?, 
  val contactInformation: String?, 
  val timezone: String
)

data class UpdateRoleRequest(
  val roleName: String?, 
  val permissions: List<String>?
)

data class UpdateStaffDetails(
  val contactInformation: String?, 
  val skills: List<String>?, 
  val phoneNumber: String?, 
  val dateOfBirth: String?
)

data class UpdateUserRequest(
  val email: String?, 
  val displayName: String?, 
  val roles: List<String>?, 
  val staffDetails: UpdateStaffDetails?, 
  val organizationId: Int?
)

data class UserResponse(
  val userId: Int, 
  val username: String, 
  val email: String, 
  val displayName: String, 
  val roles: List<String>, 
  val staffDetails: StaffDetails?, 
  val organization: OrganizationResponse, 
  val deletedAt: String?
)

data class ValidateInvitationResponse(
  val organizationId: Int, 
  val organizationName: String, 
  val roleName: String, 
  val note: String?
)
```

---

### API Documentation Generation

This `API.md` file is generated automatically from the `API_TEMPLATE.md` file and the backend route definitions.

To regenerate the `API.md` file, run the following command from the root of the project:

```bash
./gradlew generateApiDocs
```
