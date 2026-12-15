package com.example

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import com.example.ui.theme.CharcoalBorder
import com.example.ui.theme.CharcoalCard
import com.example.ui.theme.CharcoalDeep
import com.example.ui.theme.CharcoalElevated
import com.example.ui.theme.EmeraldPrimary
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.ShadowChessTheme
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
    val manager = remember(licenseManagerOverride) {
        licenseManagerOverride ?: LicenseManager.createDefault(context)
    }
    val gateState by manager.state.collectAsStateWithLifecycle()

    LaunchedEffect(manager) {
        manager.verifyOnStartupOrResume(forceNetwork = true)
    }

    // Periodic backend re-verification while app stays open
    val isActivated = gateState is LicenseGateState.Activated
    LaunchedEffect(manager, isActivated) {
        if (!isActivated) return@LaunchedEffect
        while (true) {
            delay(LicenseManager.PERIODIC_VERIFY_INTERVAL_MS)
            manager.verifyOnStartupOrResume(forceNetwork = true)
        }
    }

    // Stop active floating overlay immediately if key expires or is revoked
    LaunchedEffect(gateState) {
        if (gateState is LicenseGateState.Locked) {
            runCatching { FloatingChessService.stop(context) }
        }
    }

    DisposableEffect(lifecycleOwner, manager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { manager.verifyOnStartupOrResume(forceNetwork = false) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Brief success confirmation before transitioning into the main app
    val activatedState = gateState as? LicenseGateState.Activated
    LaunchedEffect(activatedState?.justActivatedMessage) {
        if (activatedState?.justActivatedMessage != null) {
            delay(650L)
            manager.acknowledgeActivationBanner()
        }
    }

    ShadowChessTheme {
        when (val state = gateState) {
            is LicenseGateState.Activated -> {
                if (state.justActivatedMessage != null) {
                    DarkActivationScreen(
                        isChecking = false,
                        isSubmitting = false,
                        errorMessage = null,
                        successMessage = state.justActivatedMessage,
                        expiryInfo = LicenseManager.formatExpiryNote(
                            state.expiresAtSec,
                            System.currentTimeMillis() / 1000L
                        ),
                        canRetryVerify = false,
                        onActivate = {},
                        onRetryVerify = {}
                    )
                } else {
                    val expirySummary = buildString {
                        append(
                            LicenseManager.formatExpiryNote(
                                state.expiresAtSec,
                                System.currentTimeMillis() / 1000L
                            )
                        )
                        if (!state.offlineWarning.isNullOrBlank()) {
                            append(" • Offline grace")
                        }
                    }
                    content(expirySummary)
                }
            }

            is LicenseGateState.Checking -> {
                DarkActivationScreen(
                    isChecking = true,
                    isSubmitting = false,
                    errorMessage = null,
                    successMessage = null,
                    expiryInfo = null,
                    canRetryVerify = false,
                    onActivate = {},
                    onRetryVerify = {}
                )
            }

            is LicenseGateState.Locked -> {
                DarkActivationScreen(
                    isChecking = false,
                    isSubmitting = state.isSubmitting,
                    errorMessage = state.errorMessage,
                    successMessage = null,
                    expiryInfo = state.expiryInfo,
                    canRetryVerify = state.canRetryVerify,
                    onActivate = { key -> scope.launch { manager.activateKey(key) } },
                    onRetryVerify = { scope.launch { manager.verifyOnStartupOrResume(forceNetwork = true) } }
                )
            }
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
    onActivate: (String) -> Unit,
    onRetryVerify: () -> Unit
) {
    val context = LocalContext.current
    var keyInput by rememberSaveable { mutableStateOf("") }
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
            .background(
                Brush.verticalGradient(
                    colors = listOf(CharcoalDeep, Color(0xFF101620), CharcoalDeep)
                )
            )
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
            // Branding header
            Image(
                painter = painterResource(id = R.drawable.ic_shadow_chess_logo_1796757528116),
                contentDescription = stringResource(R.string.cd_app_logo),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(78.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .border(1.5.dp, EmeraldPrimary.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                    .testTag("activation_logo")
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Shadow Chess",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "License Activation Required",
                    style = MaterialTheme.typography.titleMedium,
                    color = EmeraldPrimary
                )
            }

            // Main dark activation card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = CharcoalCard,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CharcoalBorder, RoundedCornerShape(20.dp))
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
                                color = EmeraldPrimary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Verifying device license...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    } else {
                        Text(
                            text = "Enter an unused activation key to unlock Shadow Chess on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                    tint = EmeraldPrimary
                                )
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
                                focusedBorderColor = EmeraldPrimary,
                                unfocusedBorderColor = CharcoalBorder,
                                focusedLabelColor = EmeraldPrimary,
                                unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                cursorColor = EmeraldPrimary
                            ),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("license_key_input")
                        )

                        Button(
                            onClick = { onActivate(keyInput) },
                            enabled = keyInput.isNotBlank() && !isSubmitting && successMessage == null,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldPrimary,
                                contentColor = CharcoalDeep,
                                disabledContainerColor = CharcoalElevated,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("activate_license_button")
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .testTag("license_loading_indicator"),
                                    strokeWidth = 2.5.dp,
                                    color = EmeraldPrimary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("Activating...", style = MaterialTheme.typography.labelLarge)
                            } else {
                                Text(
                                    text = "Activate Key",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (canRetryVerify && !isSubmitting) {
                            OutlinedButton(
                                onClick = onRetryVerify,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("retry_verify_license_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Retry Saved Key Verification")
                            }
                        }

                        if (!successMessage.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(EmeraldPrimary.copy(alpha = 0.14f))
                                    .border(1.dp, EmeraldPrimary.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                    .padding(12.dp)
                                    .testTag("license_success_message")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = EmeraldPrimary
                                )
                                Text(
                                    text = successMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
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
                                    .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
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

                    // Expiry information block
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = CharcoalElevated,
                        modifier = Modifier
                            .fillMaxWidth()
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
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = expiryInfo ?: "24-Hour Single-Device License",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Each key activates once on a single device and expires 24 hours after its first activation.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Telegram Key Bot card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = CharcoalCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CharcoalBorder, RoundedCornerShape(16.dp))
                    .clip(RoundedCornerShape(16.dp))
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
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(EmeraldPrimary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Send,
                                contentDescription = null,
                                tint = EmeraldPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Get Keys on Telegram",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = TELEGRAM_BOT_USERNAME,
                                style = MaterialTheme.typography.bodyMedium,
                                color = EmeraldPrimary,
                                modifier = Modifier.testTag("telegram_bot_username")
                            )
                            Text(
                                text = TELEGRAM_BOT_URL,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = "Open Telegram bot link",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (!linkFeedback.isNullOrBlank()) {
                Text(
                    text = linkFeedback!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}
