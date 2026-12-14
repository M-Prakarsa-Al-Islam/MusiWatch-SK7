package id.unsri.musiwatch.auth

import java.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class InvalidCredentialsException : Exception("username atau kata sandi salah")
class UnauthorizedException : Exception("token tidak valid atau kedaluwarsa")

@Serializable
data class LoginRequest(val username: String, val password: String)

@Serializable
data class LoginResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String,
    @SerialName("expires_in") val expiresIn: Int,
)

class AuthApi(private val client: OkHttpClient, private val baseUrl: String) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json".toMediaType()

    /** Mengembalikan access token. Dipanggil dari thread IO. */
    fun login(username: String, password: String): String {
        val body = json.encodeToString(LoginRequest(username, password))
            .toRequestBody(jsonType)
        val req = Request.Builder()
            .url("$baseUrl/v1/auth/login")
            .post(body)
            .build()
        client.newCall(req).execute().use { r ->
            if (r.code == 401) throw InvalidCredentialsException()
            if (!r.isSuccessful) throw IOException("login gagal: ${r.code}")
            return json.decodeFromString<LoginResponse>(r.body!!.string()).accessToken
        }
    }
}
