package alphainterplanetary.teven.service.invitation

import alphainterplanetary.teven.api.model.invitation.AcceptInvitationRequest
import alphainterplanetary.teven.api.model.invitation.InvitationResponse
import alphainterplanetary.teven.api.model.invitation.ValidateInvitationResponse
import alphainterplanetary.teven.core.BadRequestException
import alphainterplanetary.teven.core.Constants
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.AuthorizationException
import alphainterplanetary.teven.core.security.Permission.MANAGE_INVITATIONS_GLOBAL
import alphainterplanetary.teven.core.service.RoleService
import alphainterplanetary.teven.core.service.UserService
import alphainterplanetary.teven.core.user.AcceptInvitationResponse
import alphainterplanetary.teven.core.user.DeleteInvitationStatus
import alphainterplanetary.teven.core.user.DeleteInvitationStatus.FORBIDDEN
import alphainterplanetary.teven.core.user.DeleteInvitationStatus.NOT_FOUND
import alphainterplanetary.teven.core.user.DeleteInvitationStatus.SUCCESS
import alphainterplanetary.teven.core.user.Invitation
import alphainterplanetary.teven.data.invitation.InvitationDao
import alphainterplanetary.teven.data.invitation.InvitationStatusFilter
import alphainterplanetary.teven.service.audit.AuditService
import alphainterplanetary.teven.service.organization.OrganizationService
import io.ktor.http.HttpStatusCode
import java.time.Clock
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.Duration
import java.time.Instant
import java.util.UUID

class InvitationService(
  private val invitationDao: InvitationDao,
  private val roleService: RoleService,
  private val userService: UserService,
  private val organizationService: OrganizationService,
  private val auditService: AuditService,
  private val clock: Clock,
) {

  private fun now(): Instant = clock.instant()

  private fun Invitation.toInvitationResponse(): InvitationResponse {
    return InvitationResponse(
      invitationId = id,
      organizationId = organizationId,
      organizationName = organizationName,
      roleId = roleId,
      roleName = roleName,
      token = token,
      expiresAt = expiresAt.toString(),
      usedByUserId = usedByUserId,
      createdAt = createdAt.toString(),
      note = note,
    )
  }

  suspend fun generateInvitation(
    authContext: AuthContext,
    organizationId: Int,
    roleId: Int,
    expiresAt: Instant? = null,
    note: String? = null,
  ): InvitationResponse {
    val role = roleService.getRoleById(roleId) ?: throw IllegalArgumentException("Role not found")
    if (role.roleName !in listOf("Organizer", "Staff")) {
      throw IllegalArgumentException("Invitations can only be created for Organizer or Staff roles")
    }

    val organization = organizationService.getOrganizationById(organizationId, authContext.userId)
      ?: throw IllegalArgumentException("Organization not found")
    if (organization.deletedAt != null) {
      throw BadRequestException("Organization is deactivated.")
    }

    val token = UUID.randomUUID().toString()
    val expiration = expiresAt ?: now().plus(Duration.ofDays(7)) // Default to 7 days
    val invitation = invitationDao.createInvitation(organizationId, roleId, token, expiration, note)
    val created = invitation.copy(
      roleName = role.roleName,
      organizationName = organization.name
    ).toInvitationResponse()
    auditService.record(
      authContext = authContext,
      organizationId = created.organizationId,
      entityType = AuditEntityType.INVITATION,
      entityId = created.invitationId,
      action = AuditAction.CREATE,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Created invitation"))
        put("roleId", JsonPrimitive(created.roleId))
        put("roleName", JsonPrimitive(created.roleName))
        put("expiresAt", JsonPrimitive(created.expiresAt))
        put("hasNote", JsonPrimitive(!created.note.isNullOrBlank()))
      },
    )
    return created
  }

  suspend fun validateInvitation(token: String): ValidateInvitationResponse? {
    val invitation = invitationDao.getInvitationByToken(token)
    return if (invitation != null && invitation.expiresAt.isAfter(now()) && invitation.usedByUserId == null) {
      if (organizationService.isOrganizationDisabled(invitation.organizationId)) {
        throw AuthorizationException(HttpStatusCode.Forbidden, Constants.ORGANIZATION_DISABLED)
      }
      ValidateInvitationResponse(
        organizationId = invitation.organizationId,
        organizationName = invitation.organizationName,
        roleName = invitation.roleName,
        note = invitation.note,
      )
    } else {
      null
    }
  }

  suspend fun acceptInvitation(request: AcceptInvitationRequest): AcceptInvitationResponse {
    val invitation = invitationDao.getInvitationByToken(request.token)
      ?: return AcceptInvitationResponse(success = false, message = "Invalid or expired invitation token.")
    if (organizationService.isOrganizationDisabled(invitation.organizationId)) {
      throw AuthorizationException(HttpStatusCode.Forbidden, Constants.ORGANIZATION_DISABLED)
    }

    if (invitation.expiresAt.isBefore(now())) {
      return AcceptInvitationResponse(success = false, message = "Invitation has expired.")
    }

    if (invitation.usedByUserId != null) {
      return AcceptInvitationResponse(success = false, message = "Invitation has already been used.")
    }

    // Check if username or email already exists
    if (userService.getUserByUsername(request.username) != null) {
      return AcceptInvitationResponse(success = false, message = "Username already taken.")
    }
    if (userService.getUserByEmail(request.email) != null) {
      return AcceptInvitationResponse(success = false, message = "Email already registered.")
    }

    // Create the user
    val userId = userService.createUserFromInvitation(request, invitation)

    // Mark invitation as used
    invitationDao.markInvitationAsUsed(request.token, userId)

    auditService.recordForActor(
      actorUserId = userId,
      organizationId = invitation.organizationId,
      entityType = AuditEntityType.INVITATION,
      entityId = invitation.id,
      action = AuditAction.ACCEPT,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Accepted invitation"))
        put("usedByUserId", JsonPrimitive(userId))
        put("roleId", JsonPrimitive(invitation.roleId))
      },
    )

    return AcceptInvitationResponse(success = true, message = "Invitation accepted and user created.")
  }

  suspend fun getUnusedInvitations(
    authContext: AuthContext,
    sortBy: String? = null,
    sortOrder: String? = null,
  ): List<InvitationResponse> {
    val organizationId =
      if (authContext.hasPermission(MANAGE_INVITATIONS_GLOBAL)) null else authContext.organizationId
    return invitationDao
      .getUnusedInvitations(
        organizationId = organizationId,
        sortBy = sortBy,
        sortOrder = sortOrder,
        status = InvitationStatusFilter.ACTIVE,
      )
      .map { it.toInvitationResponse() }
  }

  /**
   * If the logged in user has global permission, or the invitation is for the user's
   * organization, attempt the soft revoke.  Otherwise return FORBIDDEN.
   */
  suspend fun deleteInvitation(
    invitationId: Int,
    authContext: AuthContext,
  ): DeleteInvitationStatus {
    val isGlobal = authContext.hasPermission(MANAGE_INVITATIONS_GLOBAL)
    if (!isGlobal && !invitationDao.hasOrganizationId(invitationId, authContext.organizationId)) {
      return FORBIDDEN
    }
    val invitation = invitationDao.getInvitationById(invitationId) ?: return NOT_FOUND
    if (!isGlobal && invitation.organizationId != authContext.organizationId) {
      return FORBIDDEN
    }
    if (invitation.deletedAt != null) return SUCCESS
    if (!invitationDao.revokeInvitation(invitationId)) return NOT_FOUND
    auditService.record(
      authContext = authContext,
      organizationId = invitation.organizationId,
      entityType = AuditEntityType.INVITATION,
      entityId = invitationId,
      action = AuditAction.REVOKE,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Revoked invitation"))
        put("roleId", JsonPrimitive(invitation.roleId))
        put("organizationId", JsonPrimitive(invitation.organizationId))
      },
    )
    return SUCCESS
  }


}