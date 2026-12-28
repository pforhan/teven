package alphainterplanetary.teven.auth

import alphainterplanetary.teven.api.model.common.failure
import alphainterplanetary.teven.core.Constants
import alphainterplanetary.teven.core.security.AuthContext
import alphainterplanetary.teven.core.security.AuthorizationException
import alphainterplanetary.teven.core.security.JwtConfig
import alphainterplanetary.teven.core.security.Permission
import alphainterplanetary.teven.core.service.UserService
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.response.respond
import io.ktor.util.AttributeKey

class ApplicationAuth(
  private val jwtConfig: JwtConfig,
  private val userService: UserService,
) {
  fun configureJwt(application: Application) {
    application.apply {
      install(Authentication) {
        jwt("auth-jwt") {
          realm = "Access to 'teven'"
          verifier(
            JWT.require(Algorithm.HMAC256(jwtConfig.secret))
              .withAudience(jwtConfig.audience)
              .withIssuer(jwtConfig.issuer)
              .build()
          )
          validate { credential ->
            if (credential.payload.audience.contains(jwtConfig.audience)) {
              val userId = credential.payload.getClaim("userId").asInt()
              if (userId != null) {
                try {
                  val context = userService.getUserContext(userId)
                  AuthContext(
                    userId = context.user.userId,
                    organizationId = context.user.organization.organizationId,
                    permissions = context.permissions.map { Permission.valueOf(it) }.toSet(),
                    organizationDisabled = context.user.organization.deletedAt != null,
                  )
                } catch (e: AuthorizationException) {
                  if (e.message == Constants.ORGANIZATION_DISABLED) {
                    attributes.put(ORG_DISABLED_KEY, true)
                  }
                  null
                } catch (_: NoSuchElementException) {
                  null
                }
              } else {
                null
              }
            } else {
              null
            }
          }
          challenge { _, _ ->
            if (call.attributes.getOrNull(ORG_DISABLED_KEY) == true) {
              call.respond(
                HttpStatusCode.Forbidden,
                failure(Constants.ORGANIZATION_DISABLED)
              )
            } else {
              call.respond(
                HttpStatusCode.Unauthorized,
                failure("Token is not valid or has expired")
              )
            }
          }
        }
      }

    }
  }

  private companion object {
    val ORG_DISABLED_KEY = AttributeKey<Boolean>("orgDisabled")
  }
}