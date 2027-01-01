package com.galaxynetmaster.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.LaunchType
import com.galaxynetmaster.SecretCodeItem
import com.galaxynetmaster.SecretCodesManager
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun SecretCodesScreen() {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var launchingId by remember { mutableStateOf<String?>(null) }
    var actionMsg by remember { mutableStateOf("") }
    var pendingConfirmItem by remember { mutableStateOf<SecretCodeItem?>(null) }
    var customCodeInput by remember { mutableStateOf("") }

    val categories = SecretCodesManager.categories

    val filteredList = remember(searchQuery, selectedCategory) {
        SecretCodesManager.allCodes.filter { item ->
            val matchCat = selectedCategory == "All" || item.category == selectedCategory
            val matchSearch = searchQuery.isBlank() ||
                item.title.contains(searchQuery, ignoreCase = true) ||
                item.code.contains(searchQuery, ignoreCase = true) ||
                item.description.contains(searchQuery, ignoreCase = true) ||
                item.pkg.contains(searchQuery, ignoreCase = true)
            matchCat && matchSearch
        }
    }

    pendingConfirmItem?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingConfirmItem = null },
            title = { Text("Caution: ${item.title}") },
            text = {
                Text(
                    "Code ${item.code} (${item.pkg}) is marked CAUTION / FACTORY.\n\n${item.description}\n\nLaunch anyway?",
                    color = TextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingConfirmItem = null
                        scope.launch {
                            launchingId = item.id
                            actionMsg = SecretCodesManager.launch(item)
                            launchingId = null
                        }
                    }
                ) { Text("Launch", color = AccentRed, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmItem = null }) { Text("Cancel") }
            },
            containerColor = DarkCard
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        if (actionMsg.isNotBlank()) {
            FeedbackCard(message = actionMsg)
            Spacer(Modifier.height(8.dp))
        }

        // Header count + custom launcher
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = AccentCyan.copy(alpha = 0.07f),
            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.3f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "SM-M326B Verified Secret Codes",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan
                    )
                    Text(
                        "${filteredList.size} / ${SecretCodesManager.allCodes.size}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = TextSecondary
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customCodeInput,
                        onValueChange = { customCodeInput = it },
                        placeholder = { Text("Run custom code e.g. 0011 or 467", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentCyan,
                            unfocusedBorderColor = DarkCardBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                actionMsg = SecretCodesManager.launchCustomCode(customCodeInput)
                            }
                        },
                        enabled = customCodeInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text("Run", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("Search code, title, or package") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentRed,
                unfocusedBorderColor = DarkPanel,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            )
        )

        Spacer(Modifier.height(8.dp))

        // Category Filter Tabs
        ScrollableTabRow(
            selectedTabIndex = categories.indexOf(selectedCategory).coerceAtLeast(0),
            containerColor = DarkBg,
            edgePadding = 0.dp
        ) {
            categories.forEach { cat ->
                val count = if (cat == "All") SecretCodesManager.allCodes.size
                else SecretCodesManager.allCodes.count { it.category == cat }
                Tab(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    text = {
                        Text(
                            "$cat ($count)",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Codes List
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filteredList, key = { it.id }) { item ->
                SecretCodeCard(
                    item = item,
                    isLoading = launchingId == item.id,
                    onCopy = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Secret Code", item.code))
                        actionMsg = "Copied ${item.code}"
                    },
                    onLaunch = {
                        if (item.caution) {
                            pendingConfirmItem = item
                        } else {
                            scope.launch {
                                launchingId = item.id
                                actionMsg = SecretCodesManager.launch(item)
                                launchingId = null
                            }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun SecretCodeCard(
    item: SecretCodeItem,
    isLoading: Boolean = false,
    onCopy: () -> Unit,
    onLaunch: () -> Unit
) {
    val badgeColor = when {
        item.caution -> Warning
        item.category == "IMS / VoLTE" -> AccentCyan
        item.category == "ServiceMode" -> AccentBlue
        item.category == "Wi-Fi & BT" -> Success
        else -> AccentRed
    }
    val typeTag = when (item.launchType) {
        LaunchType.SAMSUNG_SECRET -> "SEC"
        LaunchType.TELEPHONY_SECRET -> "TEL"
        LaunchType.ACTIVITY -> "ACT"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = BorderStroke(1.dp, if (item.caution) Warning.copy(alpha = 0.45f) else DarkCardBorder)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = DarkPanel,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = item.code,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = badgeColor.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = if (item.caution) "CAUTION" else typeTag,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy", tint = TextSecondary, modifier = Modifier.size(16.dp))
                    }
                    Button(
                        onClick = onLaunch,
                        enabled = !isLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = badgeColor),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                color = Color.Black,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(13.dp)
                            )
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Launch, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color.Black)
                            Spacer(Modifier.width(4.dp))
                            Text("Open", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                }
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            if (item.pkg.isNotBlank()) {
                Text(
                    text = item.pkg,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    fontSize = 10.sp,
                    color = TextSecondary.copy(alpha = 0.65f)
                )
            }
        }
    }
}
