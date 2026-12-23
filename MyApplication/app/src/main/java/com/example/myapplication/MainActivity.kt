package com.example.myapplication

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.myapplication.ui.theme.Typography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val enabled = mutableStateOf(false)
    private val permissionNotice = mutableStateOf(false)
    private val prefs by lazy { getSharedPreferences("shield", MODE_PRIVATE) }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val granted = canMonitor()
        prefs.edit().putBoolean("monitor", granted).apply()
        enabled.value = granted
        permissionNotice.value = !granted
    }

    private fun canMonitor() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED &&
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(this,
                Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun toggleMonitoring(on: Boolean) {
        permissionNotice.value = false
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
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = if (Build.VERSION.SDK_INT >= 26)
            android.graphics.Color.TRANSPARENT else android.graphics.Color.BLACK
        setContent {
            val systemDark = isSystemInDarkTheme()
            var darkOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
            val dark = darkOverride ?: systemDark
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = if (dark) shieldDark else shieldLight, typography = Typography) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ShieldScreen(enabled.value, ::toggleMonitoring, permissionNotice.value,
                        dark, { darkOverride = !dark }) { message ->
                        withContext(Dispatchers.Default) { ShieldModels.get(applicationContext).analyze(message) }
                    }
                }
            }
        }
    }
}

private val shieldLight = lightColorScheme(
    primary = Color(0xFF006B5F), onPrimary = Color.White,
    primaryContainer = Color(0xFFCEEFE7), onPrimaryContainer = Color(0xFF07483F),
    background = Color(0xFFF3F6F7), onBackground = Color(0xFF102C38),
    surface = Color.White, onSurface = Color(0xFF102C38),
    surfaceVariant = Color(0xFFE8EFF0), onSurfaceVariant = Color(0xFF465C65),
    outline = Color(0xFF657D85), outlineVariant = Color(0xFFD3DEE0)
)
private val shieldDark = darkColorScheme(
    primary = Color(0xFF78E2C8), onPrimary = Color(0xFF00382E),
    primaryContainer = Color(0xFF154A43), onPrimaryContainer = Color(0xFFBAF5E6),
    background = Color(0xFF0E1C24), onBackground = Color(0xFFE4EFF2),
    surface = Color(0xFF172932), onSurface = Color(0xFFE4EFF2),
    surfaceVariant = Color(0xFF253A43), onSurfaceVariant = Color(0xFFB7CDD4),
    outline = Color(0xFF8BA4AD), outlineVariant = Color(0xFF354C56)
)

private val cardShape = RoundedCornerShape(22.dp)
private const val riskyDemo = "Your account blocked. Verify account now http://example.xyz"
private const val everydayDemo = "Hi! Let's meet at the library tomorrow at 10."

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ShieldScreen(monitor: Boolean, toggle: (Boolean) -> Unit, permissionDenied: Boolean,
                          dark: Boolean, changeTheme: () -> Unit,
                          analyze: suspend (String) -> ShieldEngine.Result) {
    // Keep SMS text and scan results in memory only, not saved instance state.
    var message by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ShieldEngine.Result?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    val resultRequester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    fun updateInput(value: String) {
        message = value.take(5000)
        result = null
        error = null
    }

    Box(Modifier.fillMaxSize().systemBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(scroll)
            .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(colors.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    ShieldMark(colors.onPrimaryContainer, Modifier.size(27.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("SmartShield", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("SMS security", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
                OutlinedButton(onClick = changeTheme, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text(if (dark) "Light mode" else "Dark mode", style = MaterialTheme.typography.labelMedium)
                }
            }

            Column(Modifier.fillMaxWidth().clip(cardShape).background(
                Brush.linearGradient(listOf(Color(0xFF102D40), Color(0xFF075E59))))
                .padding(21.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(Color(0xFF83F5D1)))
                    Text("OFFLINE ANALYSIS", color = Color(0xFFA6F4DF), style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("Pause before\nyou trust.", color = Color.White,
                            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("Check suspicious texts before clicking a link or sharing information.",
                            color = Color(0xFFD1EAE8), style = MaterialTheme.typography.bodyMedium)
                    }
                    ShieldMark(Color(0xFFA6F4DF), Modifier.size(68.dp))
                }
                HorizontalDivider(color = Color(0xFF487A80))
                Text(if (monitor) "Incoming SMS alerts enabled" else "Manual scanning available",
                    color = Color.White, style = MaterialTheme.typography.labelLarge)
            }

            Card(Modifier.fillMaxWidth(), shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = colors.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Scan a message", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Paste an SMS or try a built-in example.", color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = message, onValueChange = ::updateInput,
                        label = { Text("Message text") },
                        placeholder = { Text("Enter a message here…") },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                        minLines = 4, maxLines = 7, enabled = !busy,
                        supportingText = { Text("${message.length} / 5000 characters") }
                    )
                    Text("Try an example", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { updateInput(riskyDemo); focus.clearFocus() }, enabled = !busy,
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                            Text("Suspicious SMS")
                        }
                        OutlinedButton(onClick = { updateInput(everydayDemo); focus.clearFocus() }, enabled = !busy,
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                            Text("Everyday SMS")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Button(modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                            enabled = !busy && message.isNotBlank(), shape = RoundedCornerShape(14.dp),
                            onClick = {
                                focus.clearFocus()
                                busy = true; result = null; error = null
                                val input = message
                                scope.launch {
                                    try { result = analyze(input) }
                                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch (_: Exception) { error = "Analysis unavailable. Please try again." }
                                    finally { busy = false }
                                }
                            }) {
                            if (busy) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.onSurfaceVariant)
                                Spacer(Modifier.width(9.dp))
                            }
                            Text(if (busy) "Analyzing…" else "Scan message", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(enabled = !busy && message.isNotEmpty(),
                            onClick = { updateInput(""); focus.clearFocus() },
                            shape = RoundedCornerShape(14.dp), modifier = Modifier.heightIn(min = 52.dp)) { Text("Clear") }
                    }
                    AnimatedVisibility(busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)))
                    }
                    error?.let {
                        Text(it, color = colors.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    result?.let { r ->
                        androidx.compose.foundation.layout.Box(
                            Modifier.bringIntoViewRequester(resultRequester)
                        ) {
                            RiskReport(r, dark)
                        }
                        LaunchedEffect(r) {
                            withFrameNanos { }
                            resultRequester.bringIntoView()
                        }
                    }
                }
            }

            Card(Modifier.fillMaxWidth(), shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = colors.surface)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("SMS protection", style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Text(if (monitor) "Alerts enabled" else "Alerts disabled",
                                color = if (monitor) colors.primary else colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelLarge)
                        }
                        Switch(checked = monitor, onCheckedChange = toggle,
                            modifier = Modifier.semantics { contentDescription = "Incoming SMS alerts" })
                    }
                    Text(if (monitor) "Incoming messages are checked on-device. High-risk alerts do not include the message text."
                        else "Enable SMS and notification permissions for optional high-risk message alerts.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    if (permissionDenied) Text("Permissions were not granted. You can try again or enable them in Android Settings.",
                        color = colors.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }

            SafetyTips()
            Text("On-device analysis. SmartShield does not save messages or send them to a server.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun ShieldMark(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val outline = Path().apply {
            moveTo(w * .5f, h * .07f)
            lineTo(w * .86f, h * .23f)
            lineTo(w * .84f, h * .52f)
            quadraticBezierTo(w * .80f, h * .77f, w * .5f, h * .94f)
            quadraticBezierTo(w * .20f, h * .77f, w * .16f, h * .52f)
            lineTo(w * .14f, h * .23f)
            close()
        }
        drawPath(outline, color.copy(alpha = .12f))
        drawPath(outline, color, style = Stroke(width = w * .045f, cap = StrokeCap.Round))
        drawLine(color, Offset(w * .34f, h * .49f), Offset(w * .46f, h * .61f), w * .055f, StrokeCap.Round)
        drawLine(color, Offset(w * .46f, h * .61f), Offset(w * .68f, h * .37f), w * .055f, StrokeCap.Round)
    }
}

@Composable
private fun RiskReport(result: ShieldEngine.Result, dark: Boolean) {
    val high = result.verdict == "HIGH RISK"
    val caution = result.verdict == "CAUTION"
    val accent = when {
        high -> if (dark) Color(0xFFFFB4A8) else Color(0xFFA62924)
        caution -> if (dark) Color(0xFFFFD180) else Color(0xFF805500)
        else -> if (dark) Color(0xFF8CE4BD) else Color(0xFF146849)
    }
    val background = when {
        high -> if (dark) Color(0xFF432626) else Color(0xFFFFE9E5)
        caution -> if (dark) Color(0xFF42341D) else Color(0xFFFFF0D1)
        else -> if (dark) Color(0xFF193F35) else Color(0xFFE2F4E9)
    }
    var details by remember(result) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(background)
        .animateContentSize().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SCAN RESULT", style = MaterialTheme.typography.labelSmall, color = accent, letterSpacing = 1.sp)
        Text(result.verdict, style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold, color = accent,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Text(when {
            high -> "Avoid opening links or sending money. Verify the sender through an official source."
            caution -> "The message contains signals worth checking. Verify independently before acting."
            else -> "Fewer warning signs were detected. This does not guarantee the message is safe."
        }, color = accent, style = MaterialTheme.typography.bodyMedium)

        HorizontalDivider(color = accent.copy(alpha = .25f))
        Text("Why this result?", fontWeight = FontWeight.SemiBold, color = accent)
        result.reasons.forEach { reason ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("•", color = accent)
                Text(reason, color = accent, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            }
        }
        TextButton(onClick = { details = !details }, colors = ButtonDefaults.textButtonColors(contentColor = accent),
            contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(if (details) "Hide model details −" else "Show model details +")
        }
        AnimatedVisibility(details) {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("SNN output spikes", fontWeight = FontWeight.SemiBold, color = accent)
                SpikeBar("Normal", result.hamSpikes, accent)
                SpikeBar("Spam", result.spamSpikes, accent)
                Text("Counts across 50 time steps, not probabilities or confidence percentages.",
                    color = accent, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SpikeBar(label: String, count: Int, color: Color) {
    var target by remember { mutableStateOf(0f) }
    LaunchedEffect(count) { target = (count / 50f).coerceIn(0f, 1f) }
    val fraction by animateFloatAsState(target, label = "spike count")
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = color, style = MaterialTheme.typography.labelMedium)
            Text("$count / 50", color = color, style = MaterialTheme.typography.labelMedium)
        }
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(7.dp)
            .clip(RoundedCornerShape(5.dp)), color = color, trackColor = color.copy(alpha = .15f))
    }
}

@Composable
private fun SafetyTips() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Card(Modifier.fillMaxWidth(), shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = colors.surface)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Stay one step ahead", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Never share an OTP, PIN, password, or banking details in response to a text.",
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(if (expanded) "Hide safety tips −" else "More safety tips +")
            }
            AnimatedVisibility(expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("• Open your bank’s official app instead of following a link in a text.")
                    Text("• Verify unexpected payment requests with a trusted contact.")
                    Text("• Report suspected fraud to your bank and local authorities.")
                    Text("• No automated detector catches every scam.")
                }
            }
        }
    }
}
