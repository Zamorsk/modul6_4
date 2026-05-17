import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.callloging.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.slf4j.event.Level
import java.util.*

// ==================== DTO ====================

@Serializable
data class LoginRequest(val username: String, val password: String)

@Serializable
data class LoginResponse(val token: String)

@Serializable
data class PrizeResponse(
    val year: String,
    val category: String,
    val categoryFullName: String,
    val laureates: List<LaureateResponse>
)

@Serializable
data class LaureateResponse(
    val id: String,
    val fullName: String,
    val motivation: String,
    val country: String
)

// ==================== Domain Entities ====================

data class NobelPrize(
    val year: String,
    val category: String,
    val categoryFullName: String,
    val laureates: List<Laureate>
)

data class Laureate(
    val id: String,
    val fullName: String,
    val motivation: String,
    val country: String
)

// ==================== Data ====================

private val prizes = listOf(
    NobelPrize(
        year = "1901",
        category = "physics",
        categoryFullName = "Physics",
        laureates = listOf(
            Laureate(
                id = "1",
                fullName = "Wilhelm Conrad Röntgen",
                motivation = "in recognition of the extraordinary services he has rendered by the discovery of the remarkable rays subsequently named after him",
                country = "Germany"
            )
        )
    ),
    NobelPrize(
        year = "1901",
        category = "chemistry",
        categoryFullName = "Chemistry",
        laureates = listOf(
            Laureate(
                id = "2",
                fullName = "Jacobus Henricus van 't Hoff",
                motivation = "in recognition of the extraordinary services he has rendered by the discovery of the laws of chemical dynamics and osmotic pressure in solutions",
                country = "Netherlands"
            )
        )
    ),
    NobelPrize(
        year = "1903",
        category = "physics",
        categoryFullName = "Physics",
        laureates = listOf(
            Laureate(
                id = "3",
                fullName = "Marie Curie",
                motivation = "in recognition of the extraordinary services they have rendered by their joint researches on the radiation phenomena",
                country = "France"
            ),
            Laureate(
                id = "4",
                fullName = "Pierre Curie",
                motivation = "in recognition of the extraordinary services they have rendered by their joint researches on the radiation phenomena",
                country = "France"
            )
        )
    ),
    NobelPrize(
        year = "1921",
        category = "physics",
        categoryFullName = "Physics",
        laureates = listOf(
            Laureate(
                id = "5",
                fullName = "Albert Einstein",
                motivation = "for his services to Theoretical Physics, and especially for his discovery of the law of the photoelectric effect",
                country = "Germany"
            )
        )
    ),
    NobelPrize(
        year = "1979",
        category = "peace",
        categoryFullName = "Peace",
        laureates = listOf(
            Laureate(
                id = "6",
                fullName = "Mother Teresa",
                motivation = "for her work for bringing help to suffering humanity",
                country = "India"
            )
        )
    )
)

private val validCredentials = mapOf("admin" to "password", "user" to "user123")

private const val JWT_SECRET = "mySuperSecretKeyForJWTThatIsAtLeast32CharactersLong"
private const val JWT_ISSUER = "nobel-prize-api"
private const val JWT_EXPIRY_MINUTES = 30L

// ==================== Use Cases ====================

fun validateCredentials(username: String, password: String): Boolean =
    validCredentials[username] == password

fun generateToken(username: String): String = JWT.create()
    .withIssuer(JWT_ISSUER)
    .withClaim("username", username)
    .withExpiresAt(Date(System.currentTimeMillis() + JWT_EXPIRY_MINUTES * 60 * 1000))
    .sign(Algorithm.HMAC256(JWT_SECRET))

fun getAllPrizes(): List<NobelPrize> = prizes

fun getPrizeByYearAndCategory(year: String, category: String): NobelPrize? =
    prizes.find { it.year == year && it.category == category.lowercase() }

fun getLaureatesByPrize(year: String, category: String): List<Laureate> =
    getPrizeByYearAndCategory(year, category)?.laureates ?: emptyList()

// ==================== Main Application ====================

fun main() {
    embeddedServer(Netty, port = 8081) {
        module()
    }.start(wait = true)
}

fun Application.module() {
    // Плагины
    install(ContentNegotiation) {
        json()
    }

    install(CallLogging) {
        level = Level.INFO
        format { call ->
            val method = call.request.httpMethod.value
            val path = call.request.path()
            val status = call.response.status()?.value ?: 0
            "$method $path - $status"
        }
    }

    install(CORS) {
        anyHost()
        allowMethod(HttpMethod.Options)
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowCredentials = true
    }

    install(StatusPages) {
        exception<Throwable> { call, cause ->
            call.respond(HttpStatusCode.InternalServerError, mapOf("error" to cause.message))
        }
    }

    install(Authentication) {
        jwt("auth-jwt") {
            verifier(
                JWT.require(Algorithm.HMAC256(JWT_SECRET))
                    .withIssuer(JWT_ISSUER)
                    .build()
            )
            validate { credential ->
                if (credential.payload.getClaim("username").asString() != null) {
                    JWTPrincipal(credential.payload)
                } else null
            }
        }
    }

    routing {
        get("/") {
            call.respondText(
                text = """
                    Nobel Prize API
                    
                    Available endpoints:
                    POST /auth/login - get JWT token
                    GET /prizes - list all prizes
                    GET /prizes/{year}/{category} - get prize details
                    GET /prizes/{year}/{category}/laureates - get laureates list
                    
                    Credentials: admin/password or user/user123
                """.trimIndent(),
                contentType = ContentType.Text.Plain
            )
        }

        get("/health") {
            call.respond(mapOf("status" to "OK"))
        }

        // Auth
        post("/auth/login") {
            val request = call.receive<LoginRequest>()
            if (validateCredentials(request.username, request.password)) {
                val token = generateToken(request.username)
                call.respond(LoginResponse(token))
            } else {
                call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "Invalid credentials"))
            }
        }

        authenticate("auth-jwt") {
            get("/prizes") {
                val response = getAllPrizes().map { prize ->
                    PrizeResponse(
                        year = prize.year,
                        category = prize.category,
                        categoryFullName = prize.categoryFullName,
                        laureates = prize.laureates.map { laureate ->
                            LaureateResponse(
                                id = laureate.id,
                                fullName = laureate.fullName,
                                motivation = laureate.motivation,
                                country = laureate.country
                            )
                        }
                    )
                }
                call.respond(response)
            }

            get("/prizes/{year}/{category}") {
                val year = call.parameters["year"] ?: return@get
                val category = call.parameters["category"] ?: return@get
                val prize = getPrizeByYearAndCategory(year, category)

                if (prize != null) {
                    call.respond(
                        PrizeResponse(
                            year = prize.year,
                            category = prize.category,
                            categoryFullName = prize.categoryFullName,
                            laureates = prize.laureates.map { laureate ->
                                LaureateResponse(
                                    id = laureate.id,
                                    fullName = laureate.fullName,
                                    motivation = laureate.motivation,
                                    country = laureate.country
                                )
                            }
                        )
                    )
                } else {
                    call.respond(HttpStatusCode.NotFound, mapOf("error" to "Prize not found"))
                }
            }

            get("/prizes/{year}/{category}/laureates") {
                val year = call.parameters["year"] ?: return@get
                val category = call.parameters["category"] ?: return@get
                val laureates = getLaureatesByPrize(year, category)

                if (laureates.isNotEmpty()) {
                    val response = laureates.map { laureate ->
                        LaureateResponse(
                            id = laureate.id,
                            fullName = laureate.fullName,
                            motivation = laureate.motivation,
                            country = laureate.country
                        )
                    }
                    call.respond(response)
                } else {
                    call.respond(HttpStatusCode.NotFound, mapOf("error" to "Prize not found"))
                }
            }
        }
    }
}