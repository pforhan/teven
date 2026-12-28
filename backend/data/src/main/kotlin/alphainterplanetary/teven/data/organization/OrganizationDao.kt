package alphainterplanetary.teven.data.organization

import alphainterplanetary.teven.api.model.common.PaginatedResponse
import alphainterplanetary.teven.api.model.organization.CreateOrganizationRequest
import alphainterplanetary.teven.api.model.organization.OrganizationResponse
import alphainterplanetary.teven.api.model.organization.UpdateOrganizationRequest
import alphainterplanetary.teven.core.Pagination
import alphainterplanetary.teven.data.dbQuery
import alphainterplanetary.teven.data.user.UserOrganizations
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

enum class OrganizationStatusFilter {
  ACTIVE,
  DELETED,
  ALL,
}

class OrganizationDao {

  private fun activeCondition(): Op<Boolean> = Organizations.deletedAt.isNull()

  suspend fun createOrganization(
    request: CreateOrganizationRequest,
    timezone: String,
  ): OrganizationResponse =
    dbQuery {
      val insertStatement = Organizations.insert {
        it[name] = request.name
        it[contactInformation] = request.contactInformation
        it[Organizations.timezone] = timezone
      }
      insertStatement.resultedValues?.firstOrNull()?.let { toOrganizationResponse(it) }
        ?: throw Exception("Failed to create organization")
    }

  suspend fun getOrganizations(
    search: String?,
    limit: Int?,
    offset: Long?,
    sortBy: String?,
    sortOrder: String?,
    status: OrganizationStatusFilter = OrganizationStatusFilter.ACTIVE,
  ): PaginatedResponse<OrganizationResponse> = dbQuery {
    val conditions = mutableListOf<Op<Boolean>>()
    when (status) {
      OrganizationStatusFilter.ACTIVE -> conditions.add(activeCondition())
      OrganizationStatusFilter.DELETED -> conditions.add(Organizations.deletedAt.isNotNull())
      OrganizationStatusFilter.ALL -> {}
    }
    search?.let { conditions.add(Organizations.name.lowerCase() like "%${it.lowercase()}%") }

    val query = if (conditions.isEmpty()) {
      Organizations.selectAll()
    } else {
      val combinedCondition = conditions.reduce { acc, op -> acc and op }
      Organizations.selectAll().where { combinedCondition }
    }

    val total = query.count()

    val sort = if (sortOrder == "desc") SortOrder.DESC else SortOrder.ASC
    when (sortBy) {
      "name", "organization", "organizationName" -> query.orderBy(Organizations.name, sort)
      else -> query.orderBy(Organizations.id, sort)
    }

    val effectiveOffset = offset ?: 0
    val effectiveLimit = Pagination.effectiveLimit(limit)
    query.offset(effectiveOffset)
    query.limit(effectiveLimit)

    val organizations = query.map { toOrganizationResponse(it) }

    PaginatedResponse(
      items = organizations,
      total = total,
      offset = effectiveOffset,
      limit = effectiveLimit,
    )
  }

  suspend fun getAllOrganizations(includeDeactivated: Boolean = false): List<OrganizationResponse> = dbQuery {
    val query = if (includeDeactivated) {
      Organizations.selectAll()
    } else {
      Organizations.selectAll().where { activeCondition() }
    }
    query.map { toOrganizationResponse(it) }
  }

  suspend fun getOrganizationById(
    organizationId: Int,
    includeDeactivated: Boolean = false,
  ): OrganizationResponse? = dbQuery {
    val condition = if (includeDeactivated) {
      Organizations.id eq organizationId
    } else {
      (Organizations.id eq organizationId) and activeCondition()
    }
    Organizations.selectAll()
      .where { condition }
      .map { toOrganizationResponse(it) }
      .singleOrNull()
  }

  suspend fun updateOrganization(
    organizationId: Int,
    request: UpdateOrganizationRequest,
  ): OrganizationResponse? = dbQuery {
    val updated = Organizations.update({
      (Organizations.id eq organizationId) and Organizations.deletedAt.isNull()
    }) {
      request.name?.let { name -> it[Organizations.name] = name }
      request.contactInformation?.let { contactInformation ->
        it[Organizations.contactInformation] = contactInformation
      }
      request.timezone?.let { timezone -> it[Organizations.timezone] = timezone }
    } > 0
    if (!updated) return@dbQuery null

    Organizations.selectAll()
      .where { Organizations.id eq organizationId }
      .map { toOrganizationResponse(it) }
      .singleOrNull()
  }

  suspend fun deactivateOrganization(organizationId: Int): Boolean = dbQuery {
    Organizations.update({ (Organizations.id eq organizationId) and Organizations.deletedAt.isNull() }) {
      it[deletedAt] = OffsetDateTime.now()
    } > 0
  }

  suspend fun restoreOrganization(organizationId: Int): Boolean = dbQuery {
    Organizations.update({ (Organizations.id eq organizationId) and Organizations.deletedAt.isNotNull() }) {
      it[deletedAt] = null
    } > 0
  }

  suspend fun deleteOrganization(organizationId: Int): Boolean = deactivateOrganization(organizationId)

  suspend fun assignUserToOrganization(userId: Int, organizationId: Int): Boolean = dbQuery {
    UserOrganizations.insert {
      it[UserOrganizations.userId] = userId
      it[UserOrganizations.organizationId] = organizationId
    }.insertedCount > 0
  }

  private fun toOrganizationResponse(row: ResultRow): OrganizationResponse {
    return OrganizationResponse(
      organizationId = row[Organizations.id].value,
      name = row[Organizations.name],
      contactInformation = row[Organizations.contactInformation],
      timezone = row[Organizations.timezone],
      deletedAt = row[Organizations.deletedAt]?.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
    )
  }
}
