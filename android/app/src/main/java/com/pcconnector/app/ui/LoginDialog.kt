package com.pcconnector.app.ui

import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.net.URLEncoder

const val VERIFY_PORTAL_URL =
    "https://ais-pre-qjdfgd56dtmo4znvje5rwe-1003292550426.asia-southeast1.run.app"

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
    val detectedEmails = remember { detectGoogleAccounts(context) }

    var email by remember { mutableStateOf(initialEmail.ifBlank { detectedEmails.firstOrNull().orEmpty() }) }
    var fullName by remember { mutableStateOf(initialName) }
    var validationError by remember { mutableStateOf("") }

    val deviceLabel = remember {
        "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android Phone" }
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
                        "PC Connector ব্যবহারের জন্য আপনার Gmail এবং সঠিক নাম দিয়ে লগইন কনফার্ম করুন।"
                    } else {
                        "Confirm your Gmail address and full name to activate your account."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (detectedEmails.isNotEmpty()) {
                    Text(
                        text = if (bn) "ফোনে পাওয়া Gmail অ্যাকাউন্ট (ট্যাপ করে বাছুন):" else "Detected Gmail accounts (tap to select):",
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
                                    .clickable { email = acc }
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

                OutlinedButton(
                    onClick = {
                        val trimmedEmail = email.trim()
                        val trimmedName = fullName.trim()
                        if (!trimmedEmail.contains("@") || trimmedName.isBlank()) {
                            validationError = if (bn) "সঠিক Gmail এবং আপনার নাম লিখুন।" else "Enter a valid Gmail and your full name."
                            return@OutlinedButton
                        }
                        val encodedEmail = URLEncoder.encode(trimmedEmail, "UTF-8")
                        val encodedName = URLEncoder.encode(trimmedName, "UTF-8")
                        val encodedDevice = URLEncoder.encode(deviceLabel, "UTF-8")
                        val url = "$VERIFY_PORTAL_URL/?verify=1&email=$encodedEmail&name=$encodedName&device=$encodedDevice&platform=android"
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                        onConfirm(trimmedEmail, trimmedName, true)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (bn) "Google দিয়ে ক্লাউড ভেরিফাই করুন" else "Verify with Google in Browser")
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
