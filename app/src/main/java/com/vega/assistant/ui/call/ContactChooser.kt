package com.vega.assistant.ui.call

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vega.assistant.ui.theme.NeonBlue
import com.vega.assistant.ui.theme.NeonCyan
import com.vega.assistant.ui.theme.NeonViolet
import com.vega.assistant.ui.theme.TextPrimary
import com.vega.assistant.ui.theme.TextSecondary
import com.vega.assistant.voice.VoiceAndSystemController.ContactCandidate

/** "Which one?" card. She reads the names aloud; the person can say the name, the number in the list, or just tap. */
@Composable
fun ContactChooser(
    choices: List<ContactCandidate>,
    onPick: (ContactCandidate) -> Unit,
    onCancel: () -> Unit
) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = MutableInteractionSource(), indication = null, onClick = onCancel),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(Color(0xF0182238), Color(0xF00B1020))))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(28.dp))
                .clickable(interactionSource = MutableInteractionSource(), indication = null, onClick = {})
                .padding(20.dp)
        ) {
            Text("Which one should I call?", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Tap one, or say the name or “the second one”", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
            choices.take(6).forEachIndexed { index, c ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.07f)).clickable { onPick(c) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(listOf(NeonViolet, NeonBlue, NeonCyan))),
                        contentAlignment = Alignment.Center
                    ) { Text("${index + 1}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.displayName, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val tail = c.phoneNumber.filter { it.isDigit() }.takeLast(4)
                        Text(
                            (if (c.label.isNotBlank()) c.label.replaceFirstChar { it.uppercase() } + " · " else "") + "•••• $tail",
                            color = TextSecondary, fontSize = 13.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Cancel", color = TextSecondary, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(50)).clickable(onClick = onCancel).padding(horizontal = 24.dp, vertical = 10.dp)
            )
        }
    }
}
