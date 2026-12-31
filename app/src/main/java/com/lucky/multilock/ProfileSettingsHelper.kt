package com.lucky.multilock

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// FEATURE: Multi-Profile Management Helper & Profile Wipe (Profile 1, 2, 3 & Decoy setup/removal)
@Composable
internal fun ProfileCardSection(
    title: String,
    subtitle: String,
    profileId: String,
    context: Context,
    securityManager: SecurityManager
) {
    var hasPin by remember { mutableStateOf(false) }
    var showSetDialog by remember { mutableStateOf(false) }
    var showRemoveConfirmDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(profileId) {
        hasPin = securityManager.hasProfilePin(profileId)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (hasPin) showRemoveConfirmDialog = true else showSetDialog = true
            },
        color = Color(0xFF263746),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    color = Color.LightGray,
                    fontSize = 13.sp
                )
            }
            Surface(
                color = if (hasPin) Color(0xFF00D9FF) else Color.Gray.copy(alpha = 0.3f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = if (hasPin) "Active (Tap to Remove)" else "Set PIN",
                    color = if (hasPin) Color.Black else Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }

    // 1. PIN Setup Dialog
    if (showSetDialog) {
        var pinValue by remember { mutableStateOf("") }
        var isBusy by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showSetDialog = false },
            title = { Text("Set PIN for $title", color = Color.White) },
            text = {
                Column {
                    Text("Enter a unique 6-digit PIN for $title.", color = Color.LightGray, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = pinValue,
                        onValueChange = { if (it.length <= 6) pinValue = it.filter { char -> char.isDigit() } },
                        label = { Text("6-Digit PIN") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBusy && pinValue.length == 6,
                    onClick = {
                        isBusy = true
                        scope.launch {
                            val saved = securityManager.saveProfilePin(profileId, pinValue)
                            isBusy = false
                            if (saved) {
                                hasPin = true
                                Toast.makeText(context, "$title PIN saved successfully!", Toast.LENGTH_SHORT).show()
                                showSetDialog = false
                            } else {
                                Toast.makeText(context, "PIN must differ from Main PIN and other profiles", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D9FF), contentColor = Color.Black)
                ) {
                    Text("Save PIN", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSetDialog = false }) {
                    Text("Cancel", color = Color.Gray)
                }
            },
            containerColor = Color(0xFF1E2A38)
        )
    }

    // 2. Profile Removal & Data Wipe Danger Dialog
    if (showRemoveConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirmDialog = false },
            title = { Text("Delete Profile & Wipe Data", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Are you sure to delete this profile? If you delete this profile, you can't recover your data.",
                    color = Color.LightGray,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            securityManager.removeProfilePin(profileId)
                            InternalProfileIsolationManager.wipeCompleteProfileData(context, profileId)
                            hasPin = false
                            Toast.makeText(context, "$title deleted & data wiped successfully!", Toast.LENGTH_SHORT).show()
                            showRemoveConfirmDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White)
                ) {
                    Text("OK", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showRemoveConfirmDialog = false }) {
                    Text("Cancel", color = Color.Gray)
                }
            },
            containerColor = Color(0xFF1E2A38)
        )
    }
}
