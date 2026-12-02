package alphainterplanetary.teven.data.invitation

import alphainterplanetary.teven.core.user.Invitation
import alphainterplanetary.teven.data.dbQuery
import alphainterplanetary.teven.data.organization.Organizations
import alphainterplanetary.teven.data.role.Roles
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

enum class InvitationStatusFilter {
  ACTIVE,
  REVOKED,
  ALL,
}

class InvitationDao(private val clock: Clock) {

  private fun activeCondition(): Op<Boolean> = Invitations.deletedAt.isNull()

  private fun toInvitation(row: ResultRow): Invitation = Invitation(
    id = row[Invitations.id].value,
    organizationId = row[Invitations.organizationId].value,
    organizationName = row[Organizations.name],
    roleId = row[Invitations.roleId].value,
    roleName = row[Roles.roleName],
    token = row[Invitations.token],
    expiresAt = row[Invitations.expiresAt].toInstant(),
    usedByUserId = row[Invitations.usedByUserId]?.value,
    createdAt = row[Invitations.createdAt].toInstant(),
    note = row[Invitations.note],
    deletedAt = row[Invitations.deletedAt]?.toInstant(),
    deletedByUserId = row[Invitations.deletedByUserId]?.value,
  )

  suspend fun createInvitation(
    organizationId: Int,
    roleId: Int,
    token: String,
    expiresAt: Instant,
    note: String?,
  ): Invitation = dbQuery {
    val result = Invitations.insert {
      it[Invitations.organizationId] = organizationId
      it[Invitations.roleId] = roleId
      it[Invitations.token] = token
      it[Invitations.expiresAt] = OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC)
      it[usedByUserId] = null
      it[Invitations.note] = note
      it[deletedAt] = null
      it[deletedByUserId] = null
    }
    Invitation(
      id = result[Invitations.id].value,
      organizationId = result[Invitations.organizationId].value,
      organizationName = "",
      roleId = result[Invitations.roleId].value,
      roleName = "",
      token = result[Invitations.token],
      expiresAt = result[Invitations.expiresAt].toInstant(),
      usedByUserId = null,
      createdAt = result[Invitations.createdAt].toInstant(),
      note = result[Invitations.note],
      deletedAt = null,
      deletedByUserId = null,
    )
  }

  suspend fun hasOrganizationId(invitationId: Int, organizationId: Int): Boolean = dbQuery {
    Invitations.selectAll()
      .where { (Invitations.id eq invitationId) and (Invitations.organizationId eq organizationId) }
      .count() == 1L
  }

  suspend fun getInvitationById(invitationId: Int): Invitation? = dbQuery {
    (Invitations innerJoin Roles innerJoin Organizations).selectAll()
      .where { Invitations.id eq invitationId }
      .singleOrNull()
      ?.let(::toInvitation)
  }

  suspend fun getInvitationByToken(token: String): Invitation? = dbQuery {
    (Invitations innerJoin Roles innerJoin Organizations).selectAll()
      .where { (Invitations.token eq token) and activeCondition() }
      .singleOrNull()
      ?.let(::toInvitation)
  }

  suspend fun markInvitationAsUsed(token: String, userId: Int): Boolean = dbQuery {
    Invitations.update({ (Invitations.token eq token) and activeCondition() }) {
      it[usedByUserId] = userId
    } > 0
  }


  suspend fun getUnusedInvitations(
    organizationId: Int?,
    sortBy: String? = null,
    sortOrder: String? = null,
    status: InvitationStatusFilter = InvitationStatusFilter.ACTIVE,
  ): List<Invitation> = dbQuery {
    val baseCondition = Invitations.usedByUserId.isNull() and
      (Invitations.expiresAt greaterEq OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC))
    val statusCondition = when (status) {
      InvitationStatusFilter.ACTIVE -> activeCondition()
      InvitationStatusFilter.REVOKED -> Invitations.deletedAt.isNotNull()
      InvitationStatusFilter.ALL -> null
    }
    val conditions = mutableListOf(baseCondition)
    statusCondition?.let { conditions.add(it) }
    organizationId?.let { conditions.add(Invitations.organizationId eq it) }
    val condition = conditions.reduce { acc, op -> acc and op }

    val query = (Invitations innerJoin Roles innerJoin Organizations)
      .selectAll()
      .where { condition }

    val sort = if (sortOrder == "desc") SortOrder.DESC else SortOrder.ASC
    when (sortBy) {
      "organization", "organizationName" -> query.orderBy(Organizations.name, sort)
      "role", "roleName" -> query.orderBy(Roles.roleName, sort)
      "expiresAt" -> query.orderBy(Invitations.expiresAt, sort)
      "createdAt" -> query.orderBy(Invitations.createdAt, sort)
      else -> query.orderBy(Invitations.createdAt, SortOrder.DESC)
    }

    query.map(::toInvitation)
  }

  suspend fun revokeInvitation(invitationId: Int, deletedByUserId: Int): Boolean = dbQuery {
    Invitations.update({ (Invitations.id eq invitationId) and activeCondition() }) {
      it[deletedAt] = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
      it[Invitations.deletedByUserId] = deletedByUserId
    } > 0
  }


}

