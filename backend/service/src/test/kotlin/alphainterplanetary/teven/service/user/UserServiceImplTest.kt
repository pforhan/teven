package alphainterplanetary.teven.service.user

import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.api.model.role.RoleResponse
import alphainterplanetary.teven.api.model.user.CreateUserRequest
import alphainterplanetary.teven.api.model.user.UpdateUserRequest
import alphainterplanetary.teven.core.Constants
import alphainterplanetary.teven.core.Constants.ROLE_STAFF
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.AuthorizationException
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.core.service.RoleService
import alphainterplanetary.teven.core.user.User
import alphainterplanetary.teven.data.user.StaffDetailsDao
import alphainterplanetary.teven.data.user.UserDao
import alphainterplanetary.teven.service.audit.AuditService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class UserServiceImplTest {

  private val userDao: UserDao = mockk()
  private val roleService: RoleService = mockk()
  private val staffDetailsDao: StaffDetailsDao = mockk()
  private val auditService: AuditService = mockk(relaxed = true)
  private val userService = UserServiceImpl(userDao, roleService, staffDetailsDao, auditService)

  @BeforeEach
  fun setUp() {
    coEvery { staffDetailsDao.getByUserId(any()) } returns null
    coEvery { staffDetailsDao.upsert(any(), any()) } returns Unit
  }

  @Test
  fun `createUser should create user when caller has permission`() = runBlocking {
    // Arrange
    val createUserRequest = CreateUserRequest(
      username = "testuser",
      password = "password",
      email = "test@example.com",
      displayName = "Test User",
      roles = listOf(ROLE_STAFF),
      organizationId = 1
    )
    val authContext = AuthContext(
      userId = 1,
      organizationId = 1,
      permissions = setOf(Permission.MANAGE_USERS_ORGANIZATION, Permission.CAN_ASSIGN_STAFF)
    )
    val user = User(
      userId = 1,
      username = "testuser",
      email = "test@example.com",
      displayName = "Test User",
      passwordHash = "hashed_password"
    )
    val staffRole = RoleResponse(roleId = 1, roleName = ROLE_STAFF, permissions = emptyList())
    val organization = OrganizationResponse(organizationId = 1, name = "Test Org", contactInformation = "contact", timezone = "UTC")

    coEvery { userDao.createUser(any()) } returns user
    coEvery { roleService.getRolesForUser(user.userId) } returns listOf(staffRole)
    coEvery { userDao.getOrganizationForUser(user.userId) } returns organization
    coEvery { roleService.getRoleByName(ROLE_STAFF) } returns staffRole
    coEvery { roleService.assignRoleToUser(user.userId, staffRole.roleId) } returns true

    // Act
    val result = userService.createUser(createUserRequest, authContext)

    // Assert
    assert(result.userId == user.userId)
    assert(result.username == user.username)
    assert(result.roles.contains(ROLE_STAFF))
    coVerify { userDao.createUser(any()) }
    coVerify { roleService.assignRoleToUser(user.userId, staffRole.roleId) }
  }

  @Test
  fun `createUser should throw exception when creating superadmin without permission`() {
    // Arrange
    val createUserRequest = CreateUserRequest(
      username = "testuser",
      password = "password",
      email = "test@example.com",
      displayName = "Test User",
      roles = listOf(Constants.ROLE_SUPERADMIN),
      organizationId = 1
    )
    val authContext = AuthContext(
      userId = 1,
      organizationId = 1,
      permissions = setOf(Permission.MANAGE_USERS_GLOBAL)
    )
    val superAdminRole = RoleResponse(roleId = 2, roleName = Constants.ROLE_SUPERADMIN, permissions = emptyList())

    coEvery { userDao.createUser(any()) } returns User(1, "", "", "", "")
    coEvery { roleService.getRoleByName(Constants.ROLE_SUPERADMIN) } returns superAdminRole

    // Act & Assert
    assertThrows<AuthorizationException> {
      runBlocking {
        userService.createUser(createUserRequest, authContext)
      }
    }
  }

  @Test
  fun `updateUser should throw exception when assigning superadmin without permission`() {
    // Arrange
    val userId = 1
    val updateUserRequest = UpdateUserRequest(
      roles = listOf(Constants.ROLE_SUPERADMIN)
    )
    val authContext = AuthContext(
      userId = 1,
      organizationId = 1,
      permissions = setOf(Permission.MANAGE_USERS_GLOBAL)
    )
    val user = User(userId, "test", "test@test.com", "Test", "")
    val superAdminRole = RoleResponse(roleId = 2, roleName = Constants.ROLE_SUPERADMIN, permissions = emptyList())

    coEvery { userDao.findUserById(userId, includeDeactivated = true) } returns user
    coEvery { userDao.updateUser(userId, updateUserRequest) } returns user
    coEvery { roleService.getRolesForUser(userId) } returns emptyList()
    coEvery { userDao.getOrganizationForUser(userId) } returns OrganizationResponse(organizationId = 1, name = "Test Org", contactInformation = "contact", timezone = "UTC")
    coEvery { roleService.getRoleByName(Constants.ROLE_SUPERADMIN) } returns superAdminRole

    // Act & Assert
    assertThrows<AuthorizationException> {
      runBlocking {
        userService.updateUser(userId, updateUserRequest, authContext)
      }
    }
  }

  @Test
  fun `can query all orgs if superAdmin`() = runBlocking {
    // Arrange
    val authContext = AuthContext(
      userId = 1,
      organizationId = 1,
      permissions = setOf(Permission.VIEW_USERS_GLOBAL)
    )
    val users = listOf(
      User(1, "user1", "email1", "display1", "pass1"),
      User(2, "user2", "email2", "display2", "pass2")
    )

    coEvery { userDao.getAllUsers(any()) } returns users
    coEvery { roleService.getRolesForUser(any()) } returns emptyList()
    coEvery { userDao.getOrganizationForUser(any()) } returns OrganizationResponse(organizationId = 1, name = "Test Org", contactInformation = "contact", timezone = "UTC")

    // Act
    val result = userService.getAllUsers(authContext, null)

    // Assert
    assert(result.size == 2)
    coVerify { userDao.getAllUsers(false) }
  }

  @Test
  fun `always uses logged-in orgId if not superAdmin`() = runBlocking {
    // Arrange
    val authContext = AuthContext(
      userId = 1,
      organizationId = 1,
      permissions = setOf(Permission.VIEW_USERS_ORGANIZATION)
    )
    val users = listOf(User(1, "user1", "email1", "display1", "pass1"))

    coEvery { userDao.getUsersByOrganization(1, any()) } returns users
    coEvery { roleService.getRolesForUser(any()) } returns emptyList()
    coEvery { userDao.getOrganizationForUser(any()) } returns OrganizationResponse(organizationId = 1, name = "Test Org", contactInformation = "contact", timezone = "UTC")

    // Act
    val result = userService.getAllUsers(authContext, 2) // Passing a different orgId

    // Assert
    assert(result.size == 1)
    coVerify { userDao.getUsersByOrganization(1, false) }
  }

  @Test
  fun `createUser records CREATE audit without password`() = runBlocking {
    val createUserRequest = CreateUserRequest(
      username = "testuser",
      password = "super-secret",
      email = "test@example.com",
      displayName = "Test User",
      roles = listOf(ROLE_STAFF),
      organizationId = 1
    )
    val authContext = AuthContext(
      userId = 99,
      organizationId = 1,
      permissions = setOf(Permission.MANAGE_USERS_ORGANIZATION, Permission.CAN_ASSIGN_STAFF)
    )
    val user = User(
      userId = 1,
      username = "testuser",
      email = "test@example.com",
      displayName = "Test User",
      passwordHash = "hashed_password"
    )
    val staffRole = RoleResponse(roleId = 1, roleName = ROLE_STAFF, permissions = emptyList())
    val organization = OrganizationResponse(organizationId = 1, name = "Test Org", contactInformation = "contact", timezone = "UTC")

    coEvery { userDao.createUser(any()) } returns user
    coEvery { roleService.getRolesForUser(user.userId) } returns listOf(staffRole)
    coEvery { userDao.getOrganizationForUser(user.userId) } returns organization
    coEvery { roleService.getRoleByName(ROLE_STAFF) } returns staffRole
    coEvery { roleService.assignRoleToUser(user.userId, staffRole.roleId) } returns true

    userService.createUser(createUserRequest, authContext)

    val details = io.mockk.slot<kotlinx.serialization.json.JsonObject>()
    coVerify(exactly = 1) {
      auditService.record(
        authContext = authContext,
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.USER,
        entityId = 1,
        action = alphainterplanetary.teven.core.audit.AuditAction.CREATE,
        details = capture(details),
      )
    }
    val rendered = details.captured.toString()
    assert(!rendered.contains("super-secret"))
    assert(!rendered.contains("hashed_password"))
    assert(!rendered.contains("password"))
    assert(rendered.contains("testuser"))
  }

  @Test
  fun `createUserFromInvitation records CREATE audit attributed to new user`() = runBlocking {
    val request = alphainterplanetary.teven.api.model.invitation.AcceptInvitationRequest(
      token = "tok",
      username = "newuser",
      password = "super-secret",
      email = "new@example.com",
      displayName = "New User",
    )
    val invitation = alphainterplanetary.teven.core.user.Invitation(
      id = 55,
      organizationId = 1,
      organizationName = "Org",
      roleId = 2,
      roleName = "Staff",
      token = "tok",
      expiresAt = java.time.OffsetDateTime.now().plusDays(1).toInstant(),
      usedByUserId = null,
      createdAt = java.time.OffsetDateTime.now().toInstant(),
      note = null,
    )
    val user = User(
      userId = 42,
      username = "newuser",
      email = "new@example.com",
      displayName = "New User",
      passwordHash = "hashed_password",
    )

    coEvery { userDao.createUser(any()) } returns user
    coEvery { roleService.assignRoleToUser(42, 2) } returns true

    val userId = userService.createUserFromInvitation(request, invitation)

    assert(userId == 42)
    val details = io.mockk.slot<kotlinx.serialization.json.JsonObject>()
    coVerify(exactly = 1) {
      auditService.recordForActor(
        actorUserId = 42,
        organizationId = 1,
        entityType = alphainterplanetary.teven.core.audit.AuditEntityType.USER,
        entityId = 42,
        action = alphainterplanetary.teven.core.audit.AuditAction.CREATE,
        details = capture(details),
      )
    }
    val rendered = details.captured.toString()
    assert(!rendered.contains("super-secret"))
    assert(!rendered.contains("hashed_password"))
    assert(!rendered.contains("password"))
    assert(rendered.contains("newuser"))
    assert(rendered.contains("invitationId"))
  }
}
