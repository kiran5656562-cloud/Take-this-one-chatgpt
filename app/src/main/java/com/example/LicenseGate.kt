package com.example

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private const val LICENSE_URL = "https://shadow-chess-license.shadowchesskeys.workers.dev"
private const val LICENSE_PREFS = "shadow_chess_license"

@Composable
fun LicenseGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(LICENSE_PREFS, Context.MODE_PRIVATE) }
    var activated by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val savedKey = prefs.getString("key", null)
        val expiry = prefs.getLong("expires_at", 0L)
        if (!savedKey.isNullOrBlank() && expiry > System.currentTimeMillis() / 1000L) {
            activated = true
        }
        ready = true
    }

    if (activated) {
        content()
    } else if (!ready) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
            }
        }
    } else {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Shadow Chess", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(8.dp))
                Text("Enter your 24-hour activation key from @ShadowChessKeyBot.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(20.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it.uppercase() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Activation key") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters)
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (key.isBlank() || busy) return@Button
                        busy = true
                        message = ""
                        scope.launch {
                            try {
                                val expiry = withContext(Dispatchers.IO) { activateLicense(context, key.trim()) }
                                prefs.edit().putString("key", key.trim()).putLong("expires_at", expiry).apply()
                                activated = true
                            } catch (e: Exception) {
                                message = e.message ?: "Activation failed. Check your connection and key."
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = key.isNotBlank() && !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (busy) CircularProgressIndicator() else Text("Activate")
                }
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

private fun activateLicense(context: Context, activationKey: String): Long {
    val prefs = context.getSharedPreferences(LICENSE_PREFS, Context.MODE_PRIVATE)
    var deviceId = prefs.getString("device_id", null)
    if (deviceId.isNullOrBlank()) {
        deviceId = UUID.randomUUID().toString()
        prefs.edit().putString("device_id", deviceId).apply()
    }
    val connection = (URL("$LICENSE_URL/api/activate").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 15000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
    }
    try {
        val body = JSONObject().put("key", activationKey).put("deviceId", deviceId).toString()
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        val json = JSONObject(response)
        if (status !in 200..299 || json.optBoolean("ok").not()) {
            throw IllegalStateException(json.optString("error").ifBlank { "Activation failed. Check your key." })
        }
        val expiry = json.optLong("expiresAt", 0L)
        if (expiry <= System.currentTimeMillis() / 1000L) {
            throw IllegalStateException("The activation key has expired.")
        }
        return expiry
    } finally {
        connection.disconnect()
    }
}
