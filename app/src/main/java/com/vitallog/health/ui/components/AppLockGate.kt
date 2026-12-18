package com.vitallog.health.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vitallog.health.R
import com.vitallog.health.domain.AppSecurityLockEngine
import com.vitallog.health.ui.theme.VitalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppLockGate(
    storedPinHash: String,
    failedAttempts: Int,
    lockedUntilEpochMs: Long,
    onUpdateLockout: (failedAttempts: Int, lockedUntilMs: Long) -> Unit,
    onUnlocked: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var pinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var isVerifying by remember { mutableStateOf(false) }
    var cooldownSec by remember(lockedUntilEpochMs) {
        val rem = ((lockedUntilEpochMs - System.currentTimeMillis() + 999L) / 1000L).toInt().coerceAtLeast(0)
        mutableIntStateOf(rem)
    }

    LaunchedEffect(lockedUntilEpochMs) {
        while (true) {
            val rem = ((lockedUntilEpochMs - System.currentTimeMillis() + 999L) / 1000L).toInt().coerceAtLeast(0)
            cooldownSec = rem
            if (rem <= 0) break
            delay(500L)
        }
    }

    val wrongPinText = stringResource(R.string.lock_wrong_pin)
    val cooldownFmt = stringResource(R.string.lock_cooldown, cooldownSec)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Lock,
            contentDescription = null,
            tint = VitalColors.Teal,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.lock_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.lock_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(24.dp))
        OutlinedTextField(
            value = pinInput,
            onValueChange = { next ->
                if (next.length <= 8 && next.all { it.isDigit() }) {
                    pinInput = next
                    errorMsg = null
                }
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            label = { Text("PIN (4–8)") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (cooldownSec > 0) {
            Text(cooldownFmt, color = VitalColors.Coral, style = MaterialTheme.typography.bodyMedium)
        } else if (errorMsg != null) {
            Text(errorMsg!!, color = VitalColors.Coral, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = {
                if (isVerifying) return@Button
                val candidate = pinInput
                isVerifying = true
                errorMsg = null
                scope.launch {
                    val outcome = withContext(Dispatchers.Default) {
                        AppSecurityLockEngine.evaluatePinAttempt(
                            candidatePin = candidate,
                            storedRecord = storedPinHash,
                            priorFailedAttempts = failedAttempts,
                            lockedUntilEpochMs = lockedUntilEpochMs,
                            nowMs = System.currentTimeMillis()
                        )
                    }
                    isVerifying = false
                    onUpdateLockout(outcome.failedAttempts, outcome.lockedUntilEpochMs)
                    if (outcome.unlocked) {
                        pinInput = ""
                        errorMsg = null
                        onUnlocked()
                    } else {
                        pinInput = ""
                        cooldownSec = outcome.remainingCooldownSec
                        errorMsg = if (outcome.remainingCooldownSec > 0) null else wrongPinText
                    }
                }
            },
            enabled = pinInput.length >= 4 && cooldownSec == 0 && !isVerifying,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(if (isVerifying) R.string.lock_verifying else R.string.lock_unlock))
        }
    }
}
