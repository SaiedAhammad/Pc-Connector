package com.pcconnector.app.ui

import android.Manifest
import android.accounts.AccountManager
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

fun detectGoogleAccounts(context: Context): List<String> {
    return try {
        val am = AccountManager.get(context)
        am.getAccountsByType("com.google")
            .map { it.name.trim() }
            .filter { it.contains("@") }
            .distinct()
    } catch (_: SecurityException) {
        emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountLoginDialog(
    bn: Boolean,
    initialEmail: String,
    initialName: String,
    onConfirm: (email: String, fullName: String, openCloudVerify: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var detectedEmails by remember { mutableStateOf(detectGoogleAccounts(context)) }
    var email by remember { mutableStateOf(initialEmail.ifBlank { detectedEmails.firstOrNull().orEmpty() }) }
    var fullName by remember { mutableStateOf(initialName) }
    var validationError by remember { mutableStateOf("") }

    // Native Android Account Picker shows ALL Gmail accounts on the phone (works on Android 8-15!)
    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val picked = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.trim().orEmpty()
            if (picked.contains("@")) {
                email = picked
                validationError = ""
                if (picked !in detectedEmails) {
                    detectedEmails = (listOf(picked) + detectedEmails).distinct()
                }
            }
        }
    }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val list = detectGoogleAccounts(context)
            detectedEmails = list
            if (email.isBlank() && list.isNotEmpty()) {
                email = list.first()
            }
        }
    }

    LaunchedEffect(Unit) {
        if (detectedEmails.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val hasPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.GET_ACCOUNTS
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPerm) {
                detectedEmails = detectGoogleAccounts(context)
            } else {
                runCatching { contactsPermLauncher.launch(Manifest.permission.GET_ACCOUNTS) }
            }
        }
    }

    fun openAllGmailPicker() {
        runCatching {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AccountManager.newChooseAccountIntent(
                    null,
                    null,
                    arrayOf("com.google"),
                    null,
                    null,
                    null,
                    null
                )
            } else {
                @Suppress("DEPRECATION")
                AccountManager.newChooseAccountIntent(
                    null,
                    null,
                    arrayOf("com.google"),
                    false,
                    null,
                    null,
                    null,
                    null
                )
            }
            accountPickerLauncher.launch(intent)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (bn) "অ্যাকাউন্ট লগইন কনফার্মেশন" else "Confirm Account Login",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (bn) {
                        "আপনার ফোনের Gmail বাছাই করুন এবং সঠিক নাম দিয়ে লগইন কনফার্ম করুন।"
                    } else {
                        "Pick your Gmail account from this phone and enter your full name."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedButton(
                    onClick = ::openAllGmailPicker,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (bn) "ফোনের সব Gmail দেখুন ও বাছুন" else "Show All Gmail Accounts on Phone",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (detectedEmails.isNotEmpty()) {
                    Text(
                        text = if (bn) "পাওয়া Gmail অ্যাকাউন্ট (ট্যাপ করে বাছুন):" else "Detected Gmail accounts (tap to select):",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        detectedEmails.forEach { acc ->
                            val selected = email.equals(acc, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable {
                                        email = acc
                                        validationError = ""
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = acc,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        validationError = ""
                    },
                    label = { Text(if (bn) "আপনার Gmail" else "Your Gmail") },
                    placeholder = { Text("example@gmail.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = fullName,
                    onValueChange = {
                        fullName = it
                        validationError = ""
                    },
                    label = { Text(if (bn) "আপনার সঠিক নাম" else "Your Full Name") },
                    placeholder = { Text(if (bn) "যেমন: সাইয়েদ আহম্মদ" else "e.g. Saied Ahammad") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (validationError.isNotBlank()) {
                    Text(
                        text = validationError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedEmail = email.trim()
                    val trimmedName = fullName.trim()
                    if (!trimmedEmail.contains("@") || trimmedName.isBlank()) {
                        validationError = if (bn) "সঠিক Gmail এবং আপনার নাম লিখুন।" else "Enter a valid Gmail and your full name."
                        return@Button
                    }
                    onConfirm(trimmedEmail, trimmedName, false)
                }
            ) {
                Text(if (bn) "অ্যাড / লগইন" else "Add / Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (bn) "পরে করব" else "Later")
            }
        }
    )
}
