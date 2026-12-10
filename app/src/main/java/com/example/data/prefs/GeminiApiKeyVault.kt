package com.example.data.prefs

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

object GeminiApiKeyVault {
    private const val PREF_NAME = "jarvis_gemini_vault"
    private const val KEY_LIST = "gemini_api_keys_csv"

    fun saveKeys(context: Context, rawKeys: String) {
        val cleaned = rawKeys
            .split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(",")

        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, cleaned)
            .apply()
    }

    fun getKeys(context: Context): String {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LIST, "")
            .orEmpty()
    }
}

@Composable
fun GeminiApiKeyCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var inputText by remember { mutableStateOf(GeminiApiKeyVault.getKeys(context)) }
    var savedStatus by remember { mutableStateOf("") }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Gemini API Keys (একাধিক ব্যাকআপ কী)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "একটির কোটা শেষ হলে পরের কী স্বয়ংক্রিয়ভাবে ব্যবহার হবে। একাধিক কী থাকলে কমা (,) দিয়ে লিখুন।",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "⛔ BILLING-SAFETY: Gemini Cloud বর্তমানে সম্পূর্ণ বন্ধ — কোনো Key দিয়ে কোনো Cloud request পাঠানো হয় না (Billing-enabled প্রজেক্টে বিল এড়াতে)। Key গুলো অক্ষত আছে; লোকাল কমান্ড ও ডিভাইস ভয়েস চলবে।",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            OutlinedTextField(
                value = inputText,
                onValueChange = {
                    inputText = it
                    savedStatus = ""
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("AIzaSyKey1..., AIzaSyKey2...") },
                singleLine = false,
                minLines = 2
            )
            Button(
                onClick = {
                    GeminiApiKeyVault.saveKeys(context, inputText)
                    val count = GeminiApiKeyVault.getKeys(context)
                        .split(",")
                        .filter { it.isNotBlank() }
                        .size
                    savedStatus = "$count টি API Key সেভ হয়েছে।"
                }
            ) {
                Text("Save API Keys")
            }
            if (savedStatus.isNotEmpty()) {
                Text(
                    text = savedStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
