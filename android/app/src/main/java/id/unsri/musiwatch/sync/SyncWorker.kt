package id.unsri.musiwatch.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import id.unsri.musiwatch.auth.TokenStore
import id.unsri.musiwatch.auth.UnauthorizedException
import id.unsri.musiwatch.data.AppDb
import id.unsri.musiwatch.net.BASE_URL
import id.unsri.musiwatch.net.buildClient
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SyncWorker(ctx: Context, params: WorkerParameters) :
    CoroutineWorker(ctx, params) {

    private val api = SyncApi(buildClient(ctx, withRetry = false), BASE_URL)
    private val prefs = applicationContext.getSharedPreferences(
        "sync", Context.MODE_PRIVATE
    )

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        // Belum login: data tetap PENDING di outbox, sinkronisasi dilewati.
        if (TokenStore(applicationContext).load() == null) {
            Log.w("SyncWorker", "Belum login, sinkronisasi dilewati")
            return@withContext Result.success()
        }

        try {
            val dao = AppDb.get(applicationContext).measurementDao()
            val pending = dao.pending()

            if (pending.isNotEmpty()) {
                val resp = api.push(PushBatch(pending.map { it.toChange() }))
                val (ditolak, diterima) = resp.results.partition {
                    it.status == "forbidden" || it.status == "invalid_station"
                }
                dao.applyPushResults(diterima)
                // Ditolak server: jangan diulang terus-menerus.
                ditolak.forEach {
                    dao.setSyncState(it.id, "REJECTED", dao.byId(it.id)?.version)
                }
            }

            var cursor = prefs.getLong("cursor", 0L)

            do {
                val page = api.pull(cursor)
                dao.upsertFromServer(page.changes)
                cursor = page.nextCursor
                prefs.edit().putLong("cursor", cursor).apply()
            } while (page.hasMore)

            Result.success()
        } catch (e: UnauthorizedException) {
            // Token kedaluwarsa: data outbox aman, tunggu pengguna login ulang.
            Log.w("SyncWorker", "Token tidak valid, menunggu login ulang")
            Result.success()
        } catch (e: IOException) {
            Log.e("SyncWorker", "Gagal sinkronisasi: ${e.message}")
            Result.retry()
        }
    }
}
