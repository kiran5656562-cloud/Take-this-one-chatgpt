package com.example

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.licensing.LicenseGateState
import com.example.licensing.LicenseManager
import com.example.licensing.TELEGRAM_BOT_URL
import com.example.licensing.TELEGRAM_BOT_USERNAME
import com.example.service.FloatingChessService
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.RegaliaBackgroundBrush
import com.example.ui.theme.RegaliaBlack
import com.example.ui.theme.RegaliaBorder
import com.example.ui.theme.RegaliaCard
import com.example.ui.theme.RegaliaElevated
import com.example.ui.theme.RegaliaLavender
import com.example.ui.theme.RegaliaPurpleBorder
import com.example.ui.theme.RegaliaPurplePrimary
import com.example.ui.theme.RegaliaSuccess
import com.example.ui.theme.RegaliaTextPrimary
import com.example.ui.theme.RegaliaTextSecondary
import com.example.ui.theme.RegaliaTheme
import com.example.ui.theme.RegaliaViolet
import com.example.ui.theme.regaliaButtonGradient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LicenseGate(
    licenseManagerOverride: LicenseManager? = null,
    content: @Composable (licenseExpiryText: String?) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val manager = remember(licenseManagerOverride, context) {
        licenseManagerOverride
            ?: (context.applicationContext as? ShadowChessApp)?.licenseManager
            ?: LicenseManager.createDefault(context)
    }
    val gateState by manager.state.collectAsStateWithLifecycle()
    val isOnline by manager.isOnlineFlow.collectAsStateWithLifecycle()

    LaunchedEffect(manager) {
        manager.verifyOnStartupOrResume(showCheckingWhenLocked = true)
    }

    // Immediate offline enforcement: losing internet while unlocked revokes access and requests online verification
    LaunchedEffect(manager, gateState is LicenseGateState.Activated, isOnline) {
        if (gateState is LicenseGateState.Activated && !isOnline) {
            manager.verifyOnStartupOrResume(showCheckingWhenLocked = false)
        }
    }

    // Periodic live server verification while app stays open
    val isActivated = gateState is LicenseGateState.Activated
    LaunchedEffect(manager, isActivated) {
        if (!isActivated) return@LaunchedEffect
        while (true) {
            delay(LicenseManager.PERIODIC_VERIFY_INTERVAL_MS)
            manager.verifyOnStartupOrResume(showCheckingWhenLocked = false)
        }
    }

    // Stop active floating overlay immediately if not authorized
    LaunchedEffect(gateState) {
        if (gateState is LicenseGateState.Locked) {
            runCatching { FloatingChessService.stop(context) }
        }
    }

    // Re-verify online with the server on every return from background
    DisposableEffect(lifecycleOwner, manager) {
        var hasPaused = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> hasPaused = true
                Lifecycle.Event.ON_RESUME -> {
                    if (hasPaused) {
                        hasPaused = false
                        scope.launch { manager.verifyOnStartupOrResume(showCheckingWhenLocked = false) }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Show activation welcome briefly before entering the unlocked app
    val activatedState = gateState as? LicenseGateState.Activated
    LaunchedEffect(activatedState?.justActivatedMessage) {
        if (activatedState?.justActivatedMessage != null) {
            delay(750L)
            manager.acknowledgeActivationBanner()
        }
    }

    // Prevent Back button bypass whenever app is Checking or Locked
    if (gateState !is LicenseGateState.Activated || activatedState?.justActivatedMessage != null) {
        BackHandler(enabled = true) { /* License activation required */ }
    }

    RegaliaTheme {
        AnimatedContent(
            targetState = when (val state = gateState) {
                is LicenseGateState.Activated -> if (state.justActivatedMessage != null) "welcome" else "unlocked"
                is LicenseGateState.Checking -> "splash"
                is LicenseGateState.Locked -> "locked"
            },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "regalia_license_gate_transition"
        ) { phase ->
            when (phase) {
                "unlocked" -> {
                    val active = gateState as? LicenseGateState.Activated
                    val expirySummary = active?.let {
                        LicenseManager.formatExpiryNote(
                            it.expiresAtSec,
                            System.currentTimeMillis() / 1000L
                        )
                    }
                    content(expirySummary)
                }

                "splash" -> {
                    val checking = gateState as? LicenseGateState.Checking
                    RegaliaSplashScreen(
                        statusMessage = checking?.message ?: "Verifying your REGALIA license...",
                        isOnline = isOnline
                    )
                }

                "welcome" -> {
                    val active = gateState as? LicenseGateState.Activated
                    DarkActivationScreen(
                        isChecking = false,
                        isSubmitting = false,
                        errorMessage = null,
                        successMessage = active?.justActivatedMessage,
                        expiryInfo = active?.let {
                            LicenseManager.formatExpiryNote(
                                it.expiresAtSec,
                                System.currentTimeMillis() / 1000L
                            )
                        },
                        canRetryVerify = false,
                        isOnline = isOnline,
                        onActivate = {},
                        onRetryVerify = {}
                    )
                }

                else -> {
                    val locked = gateState as? LicenseGateState.Locked
                    DarkActivationScreen(
                        isChecking = false,
                        isSubmitting = locked?.isSubmitting == true,
                        errorMessage = locked?.errorMessage,
                        successMessage = null,
                        expiryInfo = locked?.expiryInfo,
                        canRetryVerify = locked?.canRetryVerify == true,
                        isOnline = isOnline,
                        onActivate = { key -> scope.launch { manager.activateKey(key) } },
                        onRetryVerify = {
                            scope.launch { manager.verifyOnStartupOrResume(showCheckingWhenLocked = true) }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun RegaliaSplashScreen(
    statusMessage: String,
    isOnline: Boolean
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RegaliaBackgroundBrush)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("regalia_splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .shadow(18.dp, RoundedCornerShape(28.dp), ambientColor = RegaliaPurplePrimary, spotColor = RegaliaPurplePrimary)
                    .clip(RoundedCornerShape(28.dp))
                    .border(1.5.dp, RegaliaPurplePrimary.copy(alpha = 0.8f), RoundedCornerShape(28.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.regalia_knight_logo_1797342601061),
                    contentDescription = stringResource(R.string.cd_app_logo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "REGALIA",
                    style = MaterialTheme.typography.displaySmall,
                    color = RegaliaTextPrimary
                )
                Text(
                    text = "Precision Chess Mastery",
                    style = MaterialTheme.typography.titleMedium,
                    color = RegaliaLavender
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(RegaliaCard)
                    .border(1.dp, RegaliaPurpleBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(18.dp)
                        .testTag("license_loading_indicator"),
                    strokeWidth = 2.dp,
                    color = RegaliaPurplePrimary
                )
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = RegaliaTextSecondary
                )
            }

            NetworkStatusBadge(isOnline = isOnline)
        }
    }
}

@Composable
fun DarkActivationScreen(
    isChecking: Boolean,
    isSubmitting: Boolean,
    errorMessage: String?,
    successMessage: String?,
    expiryInfo: String?,
    canRetryVerify: Boolean,
    isOnline: Boolean = true,
    onActivate: (String) -> Unit,
    onRetryVerify: () -> Unit
) {
    val context = LocalContext.current
    var keyInput by rememberSaveable { mutableStateOf("") }
    var isKeyVisible by rememberSaveable { mutableStateOf(false) }
    var linkFeedback by remember { mutableStateOf<String?>(null) }

    fun openTelegramBot() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(TELEGRAM_BOT_URL))
        try {
            context.startActivity(intent)
            linkFeedback = null
        } catch (_: ActivityNotFoundException) {
            linkFeedback = "Open $TELEGRAM_BOT_URL in your browser or Telegram app."
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RegaliaBackgroundBrush)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("dark_activation_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Crowned knight logo with subtle electric purple glow
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .shadow(16.dp, RoundedCornerShape(22.dp), ambientColor = RegaliaPurplePrimary, spotColor = RegaliaPurplePrimary)
                    .clip(RoundedCornerShape(22.dp))
                    .border(1.5.dp, RegaliaPurplePrimary.copy(alpha = 0.85f), RoundedCornerShape(22.dp))
                    .testTag("activation_logo")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.regalia_knight_logo_1797342601061),
                    contentDescription = stringResource(R.string.cd_app_logo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Welcome to REGALIA",
                    style = MaterialTheme.typography.displaySmall,
                    color = RegaliaTextPrimary
                )
                Text(
                    text = "Online License Verification",
                    style = MaterialTheme.typography.titleMedium,
                    color = RegaliaLavender
                )
            }

            NetworkStatusBadge(isOnline = isOnline)

            // Main dark purple-bordered activation card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = RegaliaCard,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, RegaliaPurpleBorder, RoundedCornerShape(22.dp))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (isChecking) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(22.dp)
                                    .testTag("license_loading_indicator"),
                                strokeWidth = 2.5.dp,
                                color = RegaliaPurplePrimary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Verifying device license...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = RegaliaTextPrimary
                            )
                        }
                    } else {
                        Text(
                            text = "Enter your REGALIA activation key to verify this device online.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = RegaliaTextSecondary
                        )

                        OutlinedTextField(
                            value = keyInput,
                            onValueChange = { keyInput = it.uppercase() },
                            label = { Text("Activation Key") },
                            placeholder = { Text("SC-XXXX-XXXX-XXXX-XXXX") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Key,
                                    contentDescription = null,
                                    tint = RegaliaPurplePrimary
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { isKeyVisible = !isKeyVisible },
                                    modifier = Modifier.testTag("toggle_key_visibility_button")
                                ) {
                                    Icon(
                                        imageVector = if (isKeyVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (isKeyVisible) "Hide activation key" else "Show activation key",
                                        tint = RegaliaLavender
                                    )
                                }
                            },
                            visualTransformation = if (isKeyVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            singleLine = true,
                            enabled = !isSubmitting && successMessage == null,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (keyInput.isNotBlank() && !isSubmitting) {
                                        onActivate(keyInput)
                                    }
                                }
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = RegaliaPurplePrimary,
                                unfocusedBorderColor = RegaliaBorder,
                                focusedLabelColor = RegaliaLavender,
                                unfocusedLabelColor = RegaliaTextSecondary,
                                focusedTextColor = RegaliaTextPrimary,
                                unfocusedTextColor = RegaliaTextPrimary,
                                cursorColor = RegaliaPurplePrimary,
                                focusedContainerColor = RegaliaElevated.copy(alpha = 0.45f),
                                unfocusedContainerColor = RegaliaElevated.copy(alpha = 0.25f)
                            ),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("license_key_input")
                        )

                        val canSubmit = keyInput.isNotBlank() && !isSubmitting && successMessage == null
                        Button(
                            onClick = { onActivate(keyInput) },
                            enabled = canSubmit,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent,
                                contentColor = RegaliaTextPrimary,
                                disabledContainerColor = RegaliaElevated,
                                disabledContentColor = RegaliaTextSecondary.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("activate_license_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        brush = if (canSubmit) {
                                            regaliaButtonGradient(RegaliaPurplePrimary)
                                        } else {
                                            Brush.horizontalGradient(listOf(RegaliaElevated, RegaliaElevated))
                                        },
                                        shape = RoundedCornerShape(14.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSubmitting) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .testTag("license_loading_indicator"),
                                            strokeWidth = 2.5.dp,
                                            color = RegaliaLavender
                                        )
                                        Text(
                                            text = "Verifying online...",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = RegaliaTextPrimary
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Activate",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (canSubmit) RegaliaTextPrimary else RegaliaTextSecondary
                                    )
                                }
                            }
                        }

                        if ((canRetryVerify || !errorMessage.isNullOrBlank()) && !isSubmitting && successMessage == null) {
                            OutlinedButton(
                                onClick = onRetryVerify,
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, RegaliaPurpleBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("retry_verify_license_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    tint = RegaliaLavender,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (canRetryVerify) "Retry Online Verification" else "Retry Connection Check",
                                    color = RegaliaLavender
                                )
                            }
                        }

                        if (!successMessage.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(RegaliaPurplePrimary.copy(alpha = 0.16f))
                                    .border(1.dp, RegaliaPurplePrimary.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                    .padding(12.dp)
                                    .testTag("license_success_message")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = RegaliaSuccess
                                )
                                Text(
                                    text = successMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = RegaliaTextPrimary
                                )
                            }
                        }

                        if (!errorMessage.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.errorContainer)
                                    .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                    .padding(12.dp)
                                    .testTag("license_error_message")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    // License protection & expiry block
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = RegaliaElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, RegaliaBorder, RoundedCornerShape(12.dp))
                            .testTag("license_expiry_info")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = RegaliaLavender,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = expiryInfo ?: "24-Hour Single-Device License",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = RegaliaTextPrimary
                                )
                                Text(
                                    text = "Keys are encrypted locally with Android Keystore and verified online on every launch.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = RegaliaTextSecondary
                                )
                            }
                        }
                    }
                }
            }

            // Get Key / Support Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = RegaliaCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, RegaliaPurpleBorder, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(onClick = ::openTelegramBot)
                    .testTag("telegram_bot_link")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(listOf(RegaliaViolet.copy(alpha = 0.4f), RegaliaPurplePrimary.copy(alpha = 0.25f)))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Send,
                                contentDescription = null,
                                tint = RegaliaLavender,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Get Key / Support",
                                style = MaterialTheme.typography.titleMedium,
                                color = RegaliaTextPrimary
                            )
                            Text(
                                text = TELEGRAM_BOT_USERNAME,
                                style = MaterialTheme.typography.bodyMedium,
                                color = RegaliaPurplePrimary,
                                modifier = Modifier.testTag("telegram_bot_username")
                            )
                            Text(
                                text = TELEGRAM_BOT_URL,
                                style = MaterialTheme.typography.labelSmall,
                                color = RegaliaTextSecondary
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = "Open support link",
                        tint = RegaliaLavender,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (!linkFeedback.isNullOrBlank()) {
                Text(
                    text = linkFeedback!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = RegaliaLavender
                )
            }
        }
    }
}

@Composable
private fun NetworkStatusBadge(isOnline: Boolean) {
    val badgeTint = if (isOnline) RegaliaSuccess else MaterialTheme.colorScheme.error
    Surface(
        shape = CircleShape,
        color = RegaliaCard,
        modifier = Modifier
            .border(1.dp, badgeTint.copy(alpha = 0.45f), CircleShape)
            .testTag("network_status_indicator")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isOnline) Icons.Default.Wifi else Icons.Default.WifiOff,
                contentDescription = null,
                tint = badgeTint,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = if (isOnline) "Connected • Server verification active" else "Offline • Internet connection required",
                style = MaterialTheme.typography.labelSmall,
                color = if (isOnline) RegaliaTextSecondary else MaterialTheme.colorScheme.error
            )
        }
    }
}
