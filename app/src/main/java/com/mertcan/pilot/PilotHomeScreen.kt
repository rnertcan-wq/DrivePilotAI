package com.mertcan.pilot

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mertcan.pilot.core.ui.PilotColors
import com.mertcan.pilot.web.WebSearchResult

data class PilotChatMessage(
    val isUser: Boolean,
    val text: String
)

@Composable
fun PilotHomeScreen(
    input: String,
    messages: List<PilotChatMessage>,
    searchResults: List<WebSearchResult>,
    modelStatus: String,
    voiceStatus: String,
    isListening: Boolean,
    isBusy: Boolean,
    notificationAccessEnabled: Boolean,
    readNotificationsAloud: Boolean,
    homeAddress: String,
    workAddress: String,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onWebSearch: () -> Unit,
    onVoiceToggle: () -> Unit,
    onOpenResult: (String) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onReadNotificationsAloudChange: (Boolean) -> Unit,
    onSaveLocations: (String, String) -> Unit,
    onOpenDashcam: () -> Unit,
    onOpenDriverMonitor: () -> Unit
) {
    var showLocationDialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var homeDraft by androidx.compose.runtime.remember(homeAddress) { androidx.compose.runtime.mutableStateOf(homeAddress) }
    var workDraft by androidx.compose.runtime.remember(workAddress) { androidx.compose.runtime.mutableStateOf(workAddress) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = PilotColors.Background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "PILOT",
                        color = PilotColors.TextPrimary,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 5.sp
                    )
                    Text(
                        "AI DRIVING ASSISTANT",
                        color = PilotColors.TextSecondary,
                        fontSize = 9.sp,
                        letterSpacing = 2.sp
                    )
                }
                Surface(
                    color = if (isListening) PilotColors.AccentSoft else PilotColors.Surface,
                    shape = CircleShape
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(7.dp),
                            color = if (isListening) PilotColors.Success else PilotColors.TextSecondary,
                            shape = CircleShape
                        ) {}
                        Text(
                            if (isListening) "DİNLİYOR" else "BEKLEMEDE",
                            color = if (isListening) PilotColors.Success else PilotColors.TextSecondary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { showLocationDialog = true }) {
                    Text("EV / İŞ ADRESLERİ", color = PilotColors.Accent, fontSize = 9.sp)
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = PilotColors.Surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        "YEREL YAPAY ZEKÂ",
                        color = PilotColors.Accent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.7.sp
                    )
                    Text(
                        modelStatus,
                        color = PilotColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        voiceStatus,
                        color = PilotColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenDashcam,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("DASHCAM", fontSize = 9.sp)
                }
                OutlinedButton(
                    onClick = onOpenDriverMonitor,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("SÜRÜCÜ TAKİBİ", fontSize = 9.sp)
                }
            }

            if (notificationAccessEnabled) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = PilotColors.Surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Gelen mesajları sesli oku",
                                color = PilotColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "WhatsApp ve Telegram bildirimleri geldiğinde Türkçe seslendir.",
                                color = PilotColors.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        Switch(
                            checked = readNotificationsAloud,
                            onCheckedChange = onReadNotificationsAloudChange
                        )
                    }
                }
            }

            if (!notificationAccessEnabled) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = PilotColors.SurfaceElevated),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Mesaj bildirimleri",
                                color = PilotColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            )
                            Text(
                                "WhatsApp ve Telegram bildirimlerini okumak için izin ver.",
                                color = PilotColors.TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        TextButton(onClick = onOpenNotificationSettings) {
                            Text("İZİN VER", color = PilotColors.Accent, fontSize = 10.sp)
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (messages.isEmpty() && searchResults.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = PilotColors.Surface),
                            shape = RoundedCornerShape(22.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "YOL SENİN.",
                                    color = PilotColors.Accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 2.sp
                                )
                                Text(
                                    "Dikkatin yolda. Gerisini Pilot'a bırak.",
                                    color = PilotColors.TextPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Bir şey sor, internette araştır veya sesli komut ver.",
                                    color = PilotColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                items(messages) { message ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (message.isUser) PilotColors.AccentSoft else PilotColors.Surface
                        ),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                if (message.isUser) "SEN" else "PILOT",
                                color = if (message.isUser) PilotColors.Accent else PilotColors.Success,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                message.text,
                                color = PilotColors.TextPrimary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }

                if (searchResults.isNotEmpty()) {
                    item {
                        Text(
                            "WEB SONUÇLARI",
                            color = PilotColors.Accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp
                        )
                    }
                    items(searchResults) { result ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { onOpenResult(result.url) },
                            colors = CardDefaults.cardColors(containerColor = PilotColors.SurfaceElevated),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(13.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    result.title,
                                    color = PilotColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (result.snippet.isNotBlank()) {
                                    Text(
                                        result.snippet,
                                        color = PilotColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    result.url,
                                    color = PilotColors.Accent,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (isBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = PilotColors.Accent,
                        strokeWidth = 2.dp
                    )
                    Text("Pilot çalışıyor...", color = PilotColors.TextSecondary, fontSize = 11.sp)
                }
            }

            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isBusy,
                placeholder = { Text("Pilot'a bir şey sor...", fontSize = 12.sp) },
                shape = RoundedCornerShape(18.dp),
                singleLine = false,
                maxLines = 3
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onVoiceToggle,
                    modifier = Modifier.weight(1f),
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(if (isListening) "DİNLEMEYİ KAPAT" else "SESLİ", fontSize = 9.sp)
                }
                OutlinedButton(
                    onClick = onWebSearch,
                    modifier = Modifier.weight(1f),
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("WEB ARA", fontSize = 9.sp)
                }
                Button(
                    onClick = onSend,
                    modifier = Modifier.weight(1f),
                    enabled = !isBusy && input.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PilotColors.Accent,
                        contentColor = Color(0xFF06131B)
                    )
                ) {
                    Text("GÖNDER", fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }

            Text(
                "Sürüş sırasında ekrana bakma. Komutları yalnızca güvenli olduğunda kullan.",
                modifier = Modifier.fillMaxWidth(),
                color = PilotColors.TextSecondary,
                fontSize = 9.sp
            )
        }
    }

    if (showLocationDialog) {
        AlertDialog(
            onDismissRequest = { showLocationDialog = false },
            title = { Text("Kayıtlı adresler", color = PilotColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = homeDraft,
                        onValueChange = { homeDraft = it },
                        label = { Text("Ev adresi") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = workDraft,
                        onValueChange = { workDraft = it },
                        label = { Text("İş adresi") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveLocations(homeDraft.trim(), workDraft.trim())
                    showLocationDialog = false
                }) {
                    Text("KAYDET", color = PilotColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLocationDialog = false }) {
                    Text("İPTAL")
                }
            },
            containerColor = PilotColors.Surface
        )
    }

}
