package id.unsri.musiwatch.net

import android.content.Context
import android.os.SystemClock
import id.unsri.musiwatch.auth.AuthInterceptor
import id.unsri.musiwatch.auth.Session
import id.unsri.musiwatch.auth.TokenStore
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

// 10.0.2.2 = laptop/Windows host dilihat dari emulator. Caddy melayani HTTPS di port 8443.
const val BASE_URL = "https://10.0.2.2:8443"

fun buildClient(ctx: Context, withRetry: Boolean): OkHttpClient {
    val store = TokenStore(ctx)
    val b = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .addInterceptor(
            AuthInterceptor(
                tokenProvider = { store.load() },
                onUnauthorized = {
                    store.clear()
                    Session.set(false)
                }
            )
        )

    if (withRetry) b.addInterceptor(RetryInterceptor())
    return b.build()
}

data class CallResult(val ok: Boolean, val code: Int?, val durationMs: Long)

suspend fun runFlakyTest(
    client: OkHttpClient,
    n: Int = 20
): List<CallResult> = withContext(Dispatchers.IO) {
    (1..n).map {
        val t0 = SystemClock.elapsedRealtime()
        try {
            client.newCall(
                Request.Builder().url("$BASE_URL/v1/flaky").build()
            ).execute().use { r ->
                CallResult(
                    r.isSuccessful,
                    r.code,
                    SystemClock.elapsedRealtime() - t0
                )
            }
        } catch (e: IOException) {
            CallResult(false, null, SystemClock.elapsedRealtime() - t0)
        }
    }
}

suspend fun loadStations(
    client: OkHttpClient,
    limit: Int = 50,
    offset: Int = 0
): Pair<Long, String> = withContext(Dispatchers.IO) {
    val t0 = SystemClock.elapsedRealtime()
    client.newCall(
        Request.Builder()
            .url("$BASE_URL/v1/stations?limit=$limit&offset=$offset")
            .build()
    ).execute().use { r ->
        (SystemClock.elapsedRealtime() - t0) to (r.body?.string() ?: "")
    }
}
