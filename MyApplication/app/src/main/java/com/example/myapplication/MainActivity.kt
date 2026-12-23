package com.example.myapplication

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.myapplication.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val enabled = mutableStateOf(false)
    private val prefs by lazy { getSharedPreferences("shield", MODE_PRIVATE) }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val granted = canMonitor()
        prefs.edit().putBoolean("monitor", granted).apply()
        enabled.value = granted
    }

    private fun canMonitor() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this,
                Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun toggleMonitoring(on: Boolean) {
        if (!on) { prefs.edit().putBoolean("monitor", false).apply(); enabled.value = false; return }
        if (canMonitor()) { prefs.edit().putBoolean("monitor", true).apply(); enabled.value = true; return }
        val requested = mutableListOf(Manifest.permission.RECEIVE_SMS)
        if (Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
        permissions.launch(requested.toTypedArray())
    }

    override fun onResume() {
        super.onResume()
        enabled.value = prefs.getBoolean("monitor", false) && canMonitor()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MyApplicationTheme {
                Surface(Modifier.fillMaxSize()) {
                    ShieldScreen(enabled.value, ::toggleMonitoring) { message ->
                        withContext(Dispatchers.Default) { ShieldModels.get(applicationContext).analyze(message) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShieldScreen(monitor: Boolean, toggle: (Boolean) -> Unit,
                         analyze: suspend (String) -> ShieldEngine.Result) {
    var message by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ShieldEngine.Result?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())
        .padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("SmartShield", style = MaterialTheme.typography.headlineLarge)
        Text("Offline SMS fraud analysis", style = MaterialTheme.typography.titleMedium)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Monitor incoming SMS", Modifier.weight(1f))
                    Switch(checked = monitor, onCheckedChange = toggle)
                }
                Text(if (monitor) "Enabled: high-risk alerts contain no message text."
                     else "Optional. Enable SMS and notification permissions to receive alerts.")
            }
        }
        OutlinedTextField(message, { message = it.take(5000); result = null; error = null },
            label = { Text("Paste a suspicious SMS") }, modifier = Modifier.fillMaxWidth(),
            minLines = 4, enabled = !busy)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = !busy && message.isNotBlank(), onClick = {
                busy = true; result = null; error = null
                val input = message
                scope.launch {
                    try { result = analyze(input) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { error = "Analysis unavailable. Check the bundled model and try again." }
                    finally { busy = false }
                }
            }) { Text(if (busy) "Analyzing…" else "Analyze") }
            OutlinedButton(enabled = !busy, onClick = {
                message = ""; result = null; error = null
            }) { Text("Clear") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { r ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(r.verdict, style = MaterialTheme.typography.headlineSmall,
                        color = if (r.verdict == "HIGH RISK") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    Text("Model spikes — ham: ${r.hamSpikes}, spam: ${r.spamSpikes}")
                    r.reasons.forEach { Text("• $it") }
                    Text("Never share OTPs or trust a message solely because of this result.")
                }
            }
        }
        Text("Analysis runs on this device. Messages are not saved by SmartShield or sent to a server.",
            style = MaterialTheme.typography.bodySmall)
    }
}
