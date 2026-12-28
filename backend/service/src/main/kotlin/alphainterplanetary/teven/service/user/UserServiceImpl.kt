package alphainterplanetary.teven.service.user

import alphainterplanetary.teven.api.model.auth.LoggedInContextResponse
import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.invitation.AcceptInvitationRequest
import alphainterplanetary.teven.api.model.role.RoleResponse
import alphainterplanetary.teven.api.model.user.CreateUserRequest
import alphainterplanetary.teven.api.model.user.UpdateUserRequest
import alphainterplanetary.teven.api.model.user.UserResponse
import alphainterplanetary.teven.core.Constants
import alphainterplanetary.teven.core.audit.AuditAction
import alphainterplanetary.teven.core.audit.AuditEntityType
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.AuthorizationException
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.core.service.RoleService
import alphainterplanetary.teven.core.service.UserService
import alphainterplanetary.teven.core.user.Invitation
import alphainterplanetary.teven.core.user.User
import alphainterplanetary.teven.data.user.StaffDetailsDao
import alphainterplanetary.teven.data.user.UserDao
import alphainterplanetary.teven.data.user.UserStatusFilter
import alphainterplanetary.teven.service.audit.AuditService
import io.ktor.http.HttpStatusCode
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

class UserServiceImpl(
  private val userDao: UserDao,
  private val roleService: RoleService,
  private val staffDetailsDao: StaffDetailsDao,
  private val auditService: AuditService,
) : UserService {
  override suspend fun toUserResponse(user: User): UserResponse {
    val roles = roleService.getRolesForUser(user.userId)
    val organization = userDao.getOrganizationForUser(user.userId)
    val staffDetails = staffDetailsDao.getByUserId(user.userId)
    return UserResponse(
      userId = user.userId,
      username = user.username,
      email = user.email,
      displayName = user.displayName,
      roles = roles.map { it.roleName },
      staffDetails = staffDetails,
      organization = organization,
      deletedAt = user.deletedAt?.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
    )
  }

  override suspend fun createUser(
    createUserRequest: CreateUserRequest,
    authContext: AuthContext,
  ): UserResponse {
    val organizationIdToUse = createUserRequest.organizationId

    // Permission check for organizationId
    if (!authContext.hasPermission(Permission.MANAGE_USERS_GLOBAL) &&
      authContext.organizationId != organizationIdToUse
    ) {
      throw SecurityException("Not authorized to create users for this organization.")
    }

    val user = userDao.createUser(createUserRequest.copy(organizationId = organizationIdToUse))

    val requestedRoles = createUserRequest.roles
    requestedRoles.forEach {
      val role = authContext.verifyAssignableAndGetRole(it)
      roleService.assignRoleToUser(user.userId, role.roleId)
    }

    createUserRequest.staffDetails?.let { staffDetailsDao.upsert(user.userId, it) }

    val created = toUserResponse(user)
    auditService.record(
      authContext = authContext,
      organizationId = created.organization.organizationId,
      entityType = AuditEntityType.USER,
      entityId = created.userId,
      action = AuditAction.CREATE,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Created user"))
        put("username", JsonPrimitive(created.username))
        put("email", JsonPrimitive(created.email))
        put("displayName", JsonPrimitive(created.displayName))
        put("roles", buildJsonArray { created.roles.forEach { add(JsonPrimitive(it)) } })
      },
    )
    return created
  }

  private suspend fun AuthContext.verifyAssignableAndGetRole(
    roleName: String,
  ): RoleResponse {
    // Permission check for role assignment
    val requiredPermission = when (roleName) {
      Constants.ROLE_SUPERADMIN -> Permission.CAN_ASSIGN_SUPERADMIN
      Constants.ROLE_ORGANIZER -> Permission.CAN_ASSIGN_ORGANIZER
      Constants.ROLE_STAFF -> Permission.CAN_ASSIGN_STAFF
      else -> throw IllegalArgumentException("Unknown role: $roleName")
    }

    if (!hasPermission(requiredPermission)) {
      throw AuthorizationException(
        code = HttpStatusCode.Forbidden,
        message = "Not authorized to assign role: $roleName"
      )
    }

    return roleService.getRoleByName(roleName)
      ?: throw IllegalArgumentException("Role not found: $roleName")
  }

  override suspend fun createUserFromInvitation(
    request: AcceptInvitationRequest,
    invitation: Invitation,
  ): Int {
    val user = userDao.createUser(request.toCreateUserRequest(invitation.organizationId))
    roleService.assignRoleToUser(user.userId, invitation.roleId)
    auditService.recordForActor(
      actorUserId = user.userId,
      organizationId = invitation.organizationId,
      entityType = AuditEntityType.USER,
      entityId = user.userId,
      action = AuditAction.CREATE,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Created user (invitation)"))
        put("username", JsonPrimitive(user.username))
        put("email", JsonPrimitive(user.email))
        put("displayName", JsonPrimitive(user.displayName))
        put("invitationId", JsonPrimitive(invitation.id))
      },
    )
    return user.userId
  }

  override suspend fun getUsers(
    authContext: AuthContext,
    organizationId: Int?,
    search: String?,
    limit: Int?,
    offset: Long?,
    sortBy: String?,
    sortOrder: String?,
    status: String?,
  ): PaginatedResponse<UserResponse> {
    val canViewGlobal = authContext.hasPermission(Permission.VIEW_USERS_GLOBAL)
    val orgIdToUse = if (canViewGlobal) organizationId else authContext.organizationId

    val canRequestDeactivated =
      canViewGlobal ||
        authContext.hasPermission(Permission.MANAGE_USERS_GLOBAL) ||
        authContext.hasPermission(Permission.MANAGE_USERS_ORGANIZATION)

    val statusFilter = if (canRequestDeactivated) {
      when (status?.lowercase()) {
        "deactivated", "deleted", "inactive" -> UserStatusFilter.DEACTIVATED
        "all" -> UserStatusFilter.ALL
        else -> UserStatusFilter.ACTIVE
      }
    } else {
      UserStatusFilter.ACTIVE
    }

    val usersPaginated = userDao.getUsers(
      organizationId = orgIdToUse,
      search = search,
      limit = limit,
      offset = offset,
      sortBy = sortBy,
      sortOrder = sortOrder,
      status = statusFilter,
    )

    return PaginatedResponse(
      items = usersPaginated.items.map { toUserResponse(it) },
      total = usersPaginated.total,
      offset = usersPaginated.offset,
      limit = usersPaginated.limit,
    )
  }

  override suspend fun getAllUsers(authContext: AuthContext, organizationId: Int?): List<UserResponse> {
    val canViewGlobal = authContext.hasPermission(Permission.VIEW_USERS_GLOBAL)
    val orgIdToUse = if (canViewGlobal) organizationId else authContext.organizationId

    val users = if (orgIdToUse != null) {
      userDao.getUsersByOrganization(orgIdToUse)
    } else {
      userDao.getAllUsers()
    }
    return users.map { toUserResponse(it) }
  }

  override suspend fun getUserById(userId: Int, authContext: AuthContext?): UserResponse? {
    val isGlobalViewer = authContext?.hasPermission(Permission.VIEW_USERS_GLOBAL) == true
    val isGlobalManager = authContext?.hasPermission(Permission.MANAGE_USERS_GLOBAL) == true
    val isOrgManager = authContext?.hasPermission(Permission.MANAGE_USERS_ORGANIZATION) == true
    val canViewDeactivated = isGlobalViewer || isGlobalManager || isOrgManager
    val user = userDao.findUserById(userId, includeDeactivated = canViewDeactivated) ?: return null
    if (user.deletedAt != null) {
      if (authContext == null) return null
      val sameOrg = authContext.organizationId == userDao.getOrganizationForUser(userId).organizationId
      val allowed = isGlobalViewer || isGlobalManager || (isOrgManager && sameOrg)
      if (!allowed || !sameOrg) return null
    } else if (authContext != null && !isGlobalViewer && !isGlobalManager) {
      // org-scoped viewers/managers must only see users in their org
      val sameOrg = userDao.areInSameOrganization(authContext.userId, userId)
      if (!sameOrg) return null
    }
    return toUserResponse(user)
  }

  override suspend fun getUserByUsername(username: String): UserResponse? =
    userDao.getUserByUsername(username)?.let { toUserResponse(it) }

  override suspend fun getUserByEmail(email: String): UserResponse? =
    userDao.getUserByEmail(email)?.let { toUserResponse(it) }

  override suspend fun updateUser(
    userId: Int,
    updateUserRequest: UpdateUserRequest,
    authContext: AuthContext
  ): UserResponse? {
    val target = userDao.findUserById(userId, includeDeactivated = true) ?: return null
    if (target.deletedAt != null) return null
    val canManageGlobal = authContext.hasPermission(Permission.MANAGE_USERS_GLOBAL)
    if (!canManageGlobal) {
      val sameOrg = userDao.areInSameOrganization(authContext.userId, userId)
      if (!sameOrg) throw AuthorizationException(HttpStatusCode.Forbidden, "Not authorized to update this user.")
    }
    val before = toUserResponse(target)
    val user = userDao.updateUser(userId, updateUserRequest)
    updateUserRequest.staffDetails?.let { staffDetailsDao.upsert(userId, it) }
    val requestedRoles = updateUserRequest.roles
    if (requestedRoles != null) {
      val currentRoleNames = roleService.getRolesForUser(userId).map { it.roleName }

      // Remove roles that are no longer requested
      currentRoleNames.filter { it !in requestedRoles }.forEach { roleName ->
        roleService.getRoleByName(roleName)?.let { role ->
          roleService.removeRoleFromUser(userId, role.roleId)
        }
      }
      // Add newly requested roles
      requestedRoles.filter { it !in currentRoleNames }.forEach { roleName ->
        val role = authContext.verifyAssignableAndGetRole(roleName)
        roleService.assignRoleToUser(userId, role.roleId)
      }
    }
    val updated = user?.let { toUserResponse(it) }
    if (updated != null) {
      val changes = userChanges(
        before = before,
        after = updated,
        requestedStaffDetailsChanged = updateUserRequest.staffDetails != null,
      )
      if (changes.isNotEmpty()) {
        auditService.record(
          authContext = authContext,
          organizationId = updated.organization.organizationId,
          entityType = AuditEntityType.USER,
          entityId = userId,
          action = AuditAction.UPDATE,
          details = buildJsonObject {
            put("version", JsonPrimitive(1))
            put("summary", JsonPrimitive("Updated user"))
            put("changes", JsonObject(changes))
          },
        )
      }
    }
    return updated
  }

  override suspend fun deactivateUser(userId: Int, authContext: AuthContext): Boolean {
    if (authContext.userId == userId) {
      throw AuthorizationException(HttpStatusCode.Forbidden, "Users cannot deactivate themselves.")
    }
    val target = userDao.findUserById(userId, includeDeactivated = true) ?: return false
    val canManageGlobal = authContext.hasPermission(Permission.MANAGE_USERS_GLOBAL)
    if (!canManageGlobal) {
      val sameOrg = userDao.areInSameOrganization(authContext.userId, userId)
      if (!sameOrg) throw AuthorizationException(HttpStatusCode.Forbidden, "Not authorized to deactivate this user.")
    }
    if (target.deletedAt != null) return true
    val targetRoles = roleService.getRolesForUser(userId).map { it.roleName }
    if (Constants.ROLE_SUPERADMIN in targetRoles) {
      // prevent deactivating last super-admin
      val allUsers = userDao.getAllUsers(includeDeactivated = true)
      val activeSuperAdmins = allUsers.count { u ->
        u.deletedAt == null && roleService.getRolesForUser(u.userId).any { it.roleName == Constants.ROLE_SUPERADMIN }
      }
      if (activeSuperAdmins <= 1) {
        throw AuthorizationException(HttpStatusCode.Forbidden, "Cannot deactivate the last super-admin.")
      }
    }
    val deactivated = userDao.deactivateUser(userId)
    if (deactivated) {
      val organization = userDao.getOrganizationForUser(userId)
      auditService.record(
        authContext = authContext,
        organizationId = organization.organizationId,
        entityType = AuditEntityType.USER,
        entityId = userId,
        action = AuditAction.DELETE,
        details = buildJsonObject {
          put("version", JsonPrimitive(1))
          put("summary", JsonPrimitive("Deactivated user"))
          put("username", JsonPrimitive(target.username))
          put("displayName", JsonPrimitive(target.displayName))
        },
      )
    }
    return deactivated
  }

  override suspend fun restoreUser(userId: Int, authContext: AuthContext): UserResponse? {
    val target = userDao.findUserById(userId, includeDeactivated = true) ?: return null
    val canManageGlobal = authContext.hasPermission(Permission.MANAGE_USERS_GLOBAL)
    if (!canManageGlobal) {
      val canManageOrg = authContext.hasPermission(Permission.MANAGE_USERS_ORGANIZATION)
      val sameOrg = canManageOrg && userDao.areInSameOrganization(authContext.userId, userId)
      if (!sameOrg) {
        throw AuthorizationException(HttpStatusCode.Forbidden, "Not authorized to restore this user.")
      }
    }

    if (target.deletedAt == null) return toUserResponse(target)
    userDao.restoreUser(userId)
    val restored = userDao.findUserById(userId, includeDeactivated = false) ?: return null
    val restoredResponse = toUserResponse(restored)
    auditService.record(
      authContext = authContext,
      organizationId = restoredResponse.organization.organizationId,
      entityType = AuditEntityType.USER,
      entityId = userId,
      action = AuditAction.RESTORE,
      details = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("summary", JsonPrimitive("Restored user"))
        put("username", JsonPrimitive(restoredResponse.username))
        put("displayName", JsonPrimitive(restoredResponse.displayName))
      },
    )
    return restoredResponse
  }

  override suspend fun areInSameOrganization(userId1: Int?, userId2: Int?): Boolean {
    if (userId1 == null || userId2 == null) {
      return false
    }
    return userDao.areInSameOrganization(userId1, userId2)
  }

  override suspend fun getUserContext(userId: Int): LoggedInContextResponse {
    val user = userDao.findUserById(userId, includeDeactivated = false)
      ?: throw AuthorizationException(HttpStatusCode.Unauthorized, "User is deactivated or not found.")
    val roles = roleService.getRolesForUser(userId)
    val isSuperAdmin = roles.any { it.roleName == Constants.ROLE_SUPERADMIN }
    val response = toUserResponse(user)
    if (response.organization.deletedAt != null && !isSuperAdmin) {
      throw AuthorizationException(HttpStatusCode.Forbidden, Constants.ORGANIZATION_DISABLED)
    }
    return LoggedInContextResponse(
      user = response,
      permissions = roles.flatMap { it.permissions }.distinct(),
    )
  }

  private fun userChanges(
    before: UserResponse,
    after: UserResponse,
    requestedStaffDetailsChanged: Boolean,
  ): Map<String, JsonObject> {
    val changes = linkedMapOf<String, JsonObject>()

    fun scalar(name: String, old: Any?, new: Any?) {
      if (old != new) {
        changes[name] = buildJsonObject {
          put("from", jsonValue(old))
          put("to", jsonValue(new))
        }
      }
    }

    scalar("email", before.email, after.email)
    scalar("displayName", before.displayName, after.displayName)

    if (before.roles != after.roles) {
      changes["roles"] = buildJsonObject {
        put("from", buildJsonArray { before.roles.forEach { add(JsonPrimitive(it)) } })
        put("to", buildJsonArray { after.roles.forEach { add(JsonPrimitive(it)) } })
      }
    }

    if (before.organization.organizationId != after.organization.organizationId) {
      changes["organization"] = buildJsonObject {
        put("from", buildJsonObject {
          put("id", JsonPrimitive(before.organization.organizationId))
          put("name", JsonPrimitive(before.organization.name))
        })
        put("to", buildJsonObject {
          put("id", JsonPrimitive(after.organization.organizationId))
          put("name", JsonPrimitive(after.organization.name))
        })
      }
    }

    // Never log staff-details PII values (phone/dateOfBirth/contact info); record presence only.
    if (requestedStaffDetailsChanged || before.staffDetails != after.staffDetails) {
      val beforeSet = before.staffDetails != null
      val afterSet = after.staffDetails != null
      if (beforeSet != afterSet || requestedStaffDetailsChanged) {
        changes["staffDetails"] = buildJsonObject {
          put("from", JsonPrimitive(if (beforeSet) "set" else "none"))
          put("to", JsonPrimitive(if (afterSet) "set" else "none"))
        }
      }
    }

    return changes
  }

  private fun jsonValue(value: Any?): kotlinx.serialization.json.JsonElement = when (value) {
    null -> JsonNull
    is String -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    else -> JsonPrimitive(value.toString())
  }
}
