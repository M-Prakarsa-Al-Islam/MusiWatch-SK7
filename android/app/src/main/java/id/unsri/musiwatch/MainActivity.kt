package id.unsri.musiwatch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import id.unsri.musiwatch.auth.AuthApi
import id.unsri.musiwatch.auth.InvalidCredentialsException
import id.unsri.musiwatch.auth.Session
import id.unsri.musiwatch.auth.TokenStore
import id.unsri.musiwatch.data.AppDb
import id.unsri.musiwatch.data.MeasurementEntity
import id.unsri.musiwatch.net.BASE_URL
import id.unsri.musiwatch.net.buildClient
import id.unsri.musiwatch.sync.requestSyncNow
import id.unsri.musiwatch.sync.schedulePeriodicSync
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Session.init(TokenStore(this))

        setContent {
            MusiWatchApp()
        }
    }
}

@Composable
fun MusiWatchApp() {
    val loggedIn by Session.loggedIn.collectAsState()
    if (loggedIn) MusiWatchScreen() else LoginScreen()
}

@Composable
fun LoginScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            Text(
                text = "MusiWatch - Login",
                style = MaterialTheme.typography.titleLarge
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Username") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Kata sandi") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                enabled = !busy && username.isNotBlank() && password.isNotBlank(),
                onClick = {
                    scope.launch {
                        busy = true
                        error = ""
                        try {
                            withContext(Dispatchers.IO) {
                                val token = AuthApi(
                                    buildClient(context, withRetry = false),
                                    BASE_URL
                                ).login(username.trim(), password)
                                TokenStore(context).save(token)
                            }
                            password = ""
                            Session.set(true)
                            requestSyncNow(context)
                        } catch (e: InvalidCredentialsException) {
                            error = "Username atau kata sandi salah."
                        } catch (e: IOException) {
                            error = "Tidak dapat terhubung ke server " +
                                "(cek jaringan atau sertifikat)."
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (busy) "Memproses..." else "Masuk")
            }

            if (error.isNotEmpty()) {
                Text(text = error, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun MusiWatchScreen() {
    val context = LocalContext.current
    val dao = remember { AppDb.get(context).measurementDao() }
    val scope = rememberCoroutineScope()

    val measurements by dao.observeAll()
        .collectAsState(initial = emptyList())

    var stationId by remember { mutableStateOf("") }
    var officerId by remember { mutableStateOf("") }
    var ph by remember { mutableStateOf("") }
    var turbidity by remember { mutableStateOf("") }
    var temperature by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        schedulePeriodicSync(context)
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            Text(
                text = "MusiWatch - P4a Secure Sync",
                style = MaterialTheme.typography.titleLarge
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = stationId,
                onValueChange = { stationId = it },
                label = { Text("Station ID") },
                modifier = Modifier.fillMaxWidth()
            )

            // Server mengisi officer dari token (klaim sub); isian ini diabaikan server.
            OutlinedTextField(
                value = officerId,
                onValueChange = { officerId = it },
                label = { Text("Officer ID") },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = ph,
                onValueChange = { ph = it },
                label = { Text("pH") },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = turbidity,
                onValueChange = { turbidity = it },
                label = { Text("Turbidity (NTU)") },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = temperature,
                onValueChange = { temperature = it },
                label = { Text("Temperature (°C)") },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note") },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = {
                    if (stationId.isBlank() || officerId.isBlank()) {
                        message = "Station ID dan Officer ID wajib diisi."
                    } else {
                        scope.launch {
                            val entity = MeasurementEntity(
                                stationId = stationId,
                                officerId = officerId,
                                ph = ph.toDoubleOrNull(),
                                turbidityNtu = turbidity.toDoubleOrNull(),
                                tempC = temperature.toDoubleOrNull(),
                                note = note.ifBlank { null },
                                measuredAt = System.currentTimeMillis()
                            )

                            dao.upsert(entity)
                            message = "Data berhasil disimpan secara lokal."
                            requestSyncNow(context)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Simpan Pengukuran")
            }

            Button(
                onClick = { requestSyncNow(context) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Sinkronkan Sekarang")
            }

            OutlinedButton(
                onClick = {
                    TokenStore(context).clear()
                    Session.set(false)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Keluar")
            }

            Text(text = message)

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp)
            )

            Text(
                text = "Daftar Pengukuran (${measurements.size})",
                style = MaterialTheme.typography.titleMedium
            )

            LazyColumn {
                items(measurements) { item ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Text("Station: ${item.stationId}")
                            Text("Officer: ${item.officerId}")
                            Text("pH: ${item.ph ?: "-"}")
                            Text("Turbidity: ${item.turbidityNtu ?: "-"}")
                            Text("Temperature: ${item.tempC ?: "-"}")
                            Text("Status: ${item.syncState}")
                        }
                    }
                }
            }
        }
    }
}
