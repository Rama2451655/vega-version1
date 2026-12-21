package com.vega.assistant.ui.call

import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vega.assistant.ui.theme.AmoledVoid
import com.vega.assistant.ui.theme.VegaTheme
import com.vega.assistant.ui.theme.TextPrimary

/** A simple dial pad. It also lets Android accept the app as the phone app (needed for hold and conference calls). */
class DialerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val start = intent?.data?.schemeSpecificPart.orEmpty()
        setContent { VegaTheme { DialPad(start) { number -> place(number) } } }
    }

    private fun place(number: String) {
        if (number.isBlank()) return
        runCatching {
            (getSystemService(TELECOM_SERVICE) as TelecomManager).placeCall(Uri.fromParts("tel", number, null), Bundle())
        }
        finish()
    }
}

@Composable
private fun DialPad(start: String, onCall: (String) -> Unit) {
    var number by remember { mutableStateOf(start) }
    val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")
    Column(
        Modifier.fillMaxSize().background(AmoledVoid).statusBarsPadding().navigationBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(1f))
        Text(number.ifEmpty { " " }, color = TextPrimary, fontSize = 38.sp, fontWeight = FontWeight.Light, maxLines = 1)
        Spacer(Modifier.height(24.dp))
        keys.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { k ->
                    Box(
                        Modifier.size(74.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape).clickable { number += k },
                        contentAlignment = Alignment.Center
                    ) { Text(k, color = TextPrimary, fontSize = 28.sp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(74.dp))
            Box(
                Modifier.size(74.dp).clip(CircleShape).background(Color(0xFF2FD36B)).clickable { onCall(number) },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Default.Call, "Call", tint = Color.White, modifier = Modifier.size(34.dp)) }
            Box(Modifier.size(74.dp).clip(CircleShape).clickable { number = number.dropLast(1) }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Backspace, "Delete", tint = TextPrimary, modifier = Modifier.size(28.dp))
            }
        }
    }
}
