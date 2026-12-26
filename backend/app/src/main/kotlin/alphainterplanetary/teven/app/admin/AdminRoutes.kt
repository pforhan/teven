package alphainterplanetary.teven.app.admin

import alphainterplanetary.teven.api.model.common.success
import alphainterplanetary.teven.auth.withPermission
import alphainterplanetary.teven.core.security.Permission.MANAGE_ORGANIZATIONS_GLOBAL
import alphainterplanetary.teven.data.populateTestData
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route

fun Route.adminRoutes() {
  route("/api/admin") {
    withPermission(MANAGE_ORGANIZATIONS_GLOBAL) {
      post("/seed-test-data") {
        populateTestData()
        call.respond(HttpStatusCode.OK, success(mapOf("message" to "Test data seeded")))
      }
    }
  }
}
