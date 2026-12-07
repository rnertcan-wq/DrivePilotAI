package com.mertcan.pilot

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.session.MediaSessionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.work.WorkManager
import com.mertcan.pilot.agent.MediaCommand
import com.mertcan.pilot.agent.MessagingApp
import com.mertcan.pilot.agent.PilotAction
import com.mertcan.pilot.agent.PilotCommandRouter
import com.mertcan.pilot.agent.TargetApp
import com.mertcan.pilot.ai.LocalAiEngine
import com.mertcan.pilot.core.ui.PilotTheme
import com.mertcan.pilot.core.voice.PilotVoiceService
import com.mertcan.pilot.notification.PilotNotificationListenerService
import com.mertcan.pilot.setup.ModelBootstrapper
import com.mertcan.pilot.web.WebSearchRepository
import com.mertcan.pilot.web.WebSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.Locale

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ModelBootstrapper.enqueueIfNeeded(applicationContext)

        setContent {
            val scope = rememberCoroutineScope()
            val localAi = remember { LocalAiEngine(applicationContext) }
            val webSearch = remember { WebSearchRepository() }

            var input by remember { mutableStateOf("") }
            var messages by remember { mutableStateOf(emptyList<PilotChatMessage>()) }
            var searchResults by remember { mutableStateOf(emptyList<WebSearchResult>()) }
            var modelStatus by remember { mutableStateOf("Yerel model dosyaları kontrol ediliyor…") }
            var voiceStatus by remember { mutableStateOf("Sesli asistan kapalı") }
            var isListening by remember { mutableStateOf(false) }
            var isBusy by remember { mutableStateOf(false) }
            var modelLoadAttempted by remember { mutableStateOf(false) }
            var notificationAccessEnabled by remember { mutableStateOf(hasNotificationAccess()) }
            val messagePreferences = remember {
                getSharedPreferences(PilotNotificationListenerService.PREFS, MODE_PRIVATE)
            }
            var readNotificationsAloud by remember {
                mutableStateOf(messagePreferences.getBoolean(PilotNotificationListenerService.KEY_READ_ALOUD, false))
            }
            val profilePreferences = remember {
                getSharedPreferences("pilot_profile", MODE_PRIVATE)
            }
            var homeAddress by remember {
                mutableStateOf(profilePreferences.getString("home_address", "").orEmpty())
            }
            var workAddress by remember {
                mutableStateOf(profilePreferences.getString("work_address", "").orEmpty())
            }
            var ttsReady by remember { mutableStateOf(false) }
            val tts = remember {
                TextToSpeech(applicationContext) { status ->
                    ttsReady = status == TextToSpeech.SUCCESS
                }
            }

            LaunchedEffect(ttsReady) {
                if (ttsReady) tts.language = Locale.forLanguageTag("tr-TR")
            }

            DisposableEffect(tts) {
                onDispose {
                    runCatching { tts.stop() }
                    tts.shutdown()
                }
            }

            fun speak(text: String) {
                if (text.isBlank()) return
                if (isListening) {
                    startService(
                        Intent(this@MainActivity, PilotVoiceService::class.java)
                            .setAction(PilotVoiceService.ACTION_SPEAK_TEXT)
                            .putExtra(PilotVoiceService.EXTRA_SPEAK_TEXT, text)
                    )
                } else if (ttsReady) {
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pilot_assistant_reply")
                }
            }

            fun addAssistantMessage(text: String) {
                messages = messages + PilotChatMessage(isUser = false, text = text)
            }

            fun openNotificationSettings() {
                runCatching {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }.onFailure {
                    addAssistantMessage("Bildirim erişimi ayarları bu cihazda açılamadı.")
                }
            }

            fun openNavigation(destination: String) {
                val navigationIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("google.navigation:q=${Uri.encode(destination)}")
                ).apply {
                    setPackage("com.google.android.apps.maps")
                }

                runCatching {
                    startActivity(navigationIntent)
                }.onFailure {
                    val browserIntent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${Uri.encode(destination)}")
                    )
                    runCatching { startActivity(browserIntent) }
                        .onFailure { addAssistantMessage("Harita uygulaması açılamadı.") }
                }
            }

            fun openDialer(query: String) {
                val digits = query.filter { it.isDigit() || it == '+' }
                if (digits.length >= 3 && digits.length == query.count { it.isDigit() || it == '+' }) {
                    runCatching {
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", digits, null)))
                    }.onFailure {
                        addAssistantMessage("Telefon uygulaması açılamadı.")
                    }
                } else {
                    addAssistantMessage("Kişi adıyla arama için Kişiler izni ve eşleşen kayıt gerekir. Şimdilik telefon numarasıyla arama yapabilirsin.")
                }
            }

            fun shareMessage(app: MessagingApp, message: String) {
                val targetPackage = when (app) {
                    MessagingApp.WHATSAPP -> "com.whatsapp"
                    MessagingApp.TELEGRAM -> "org.telegram.messenger"
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                    setPackage(targetPackage)
                }
                runCatching {
                    startActivity(Intent.createChooser(intent, "Mesajı kime göndereceğini seç"))
                }.onFailure {
                    addAssistantMessage(
                        if (app == MessagingApp.WHATSAPP) "WhatsApp yüklü değil veya açılamadı."
                        else "Telegram yüklü değil veya açılamadı."
                    )
                }
            }

            fun openApp(app: TargetApp) {
                if (app == TargetApp.BLUETOOTH_SETTINGS) {
                    runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                        .onFailure { addAssistantMessage("Bluetooth ayarları açılamadı.") }
                    return
                }
                val packageName = when (app) {
                    TargetApp.SPOTIFY -> "com.spotify.music"
                    TargetApp.YOUTUBE_MUSIC -> "com.google.android.apps.youtube.music"
                    TargetApp.GOOGLE_MAPS -> "com.google.android.apps.maps"
                    TargetApp.BLUETOOTH_SETTINGS -> return
                }
                val launch = packageManager.getLaunchIntentForPackage(packageName)
                if (launch == null) {
                    addAssistantMessage("İstenen uygulama bu telefonda yüklü değil.")
                } else {
                    runCatching { startActivity(launch) }
                        .onFailure { addAssistantMessage("Uygulama açılamadı.") }
                }
            }

            fun controlMedia(command: MediaCommand) {
                if (!hasNotificationAccess()) {
                    addAssistantMessage("Medya kontrolü için bildirim erişimine izin vermelisin.")
                    openNotificationSettings()
                    return
                }
                try {
                    val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
                    val controllers = manager.getActiveSessions(
                        PilotNotificationListenerService.component(this@MainActivity)
                    )
                    val controller = controllers.firstOrNull {
                        it.packageName == "com.spotify.music" ||
                            it.packageName == "com.google.android.apps.youtube.music"
                    }
                    if (controller == null) {
                        addAssistantMessage("Aktif Spotify veya YouTube Music oturumu bulunamadı.")
                        return
                    }
                    when (command) {
                        MediaCommand.PLAY -> controller.transportControls.play()
                        MediaCommand.PAUSE -> controller.transportControls.pause()
                        MediaCommand.NEXT -> controller.transportControls.skipToNext()
                        MediaCommand.PREVIOUS -> controller.transportControls.skipToPrevious()
                    }
                    addAssistantMessage("Medya komutu gönderildi.")
                } catch (_: SecurityException) {
                    addAssistantMessage("Medya oturumlarına erişilemiyor. Bildirim erişimini kontrol et.")
                } catch (_: Exception) {
                    addAssistantMessage("Medya kontrolü başarısız oldu.")
                }
            }

            fun readLatestMessages() {
                if (!hasNotificationAccess()) {
                    addAssistantMessage("WhatsApp ve Telegram bildirimlerini okuyabilmem için bildirim erişimi gerekli.")
                    openNotificationSettings()
                    return
                }
                val raw = getSharedPreferences(
                    PilotNotificationListenerService.PREFS,
                    MODE_PRIVATE
                ).getString(PilotNotificationListenerService.KEY_ITEMS, "[]")

                val items = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
                if (items.length() == 0) {
                    addAssistantMessage("Henüz yeni WhatsApp veya Telegram bildirimi gelmedi.")
                    return
                }

                val summary = buildString {
                    append("Son mesaj bildirimleri:\n")
                    for (index in 0 until minOf(5, items.length())) {
                        val item = items.optJSONObject(index) ?: continue
                        val app = when (item.optString("packageName")) {
                            "com.whatsapp", "com.whatsapp.w4b" -> "WhatsApp"
                            else -> "Telegram"
                        }
                        append("\n$app — ")
                        append(item.optString("title", "Gönderen"))
                        append(": ")
                        append(item.optString("text", "İçerik yok"))
                    }
                    append("\n\nYalnızca bildirim olarak gelen yeni mesajlar gösterilir; sohbet geçmişine erişilmez.")
                }
                addAssistantMessage(summary)
                speak(summary)
            }

            suspend fun performWebSearch(query: String) {
                if (query.isBlank()) {
                    addAssistantMessage("Ne aramamı istediğini yaz.")
                    return
                }
                searchResults = emptyList()
                val results = webSearch.search(query)
                searchResults = results
                if (results.isEmpty()) {
                    addAssistantMessage("Bu arama için sonuç bulamadım. Başka kelimelerle deneyebilirsin.")
                    return
                }

                val sourceContext = results.take(5).mapIndexed { index, result ->
                    "[${index + 1}] ${result.title}\n${result.snippet}\n${result.url}"
                }.joinToString("\n\n")

                val answer = if (localAi.isModelLoaded()) {
                    localAi.answer(
                        userPrompt = "Kullanıcının sorusu: $query\n\nWeb arama sonuçları:\n$sourceContext\n\n" +
                            "Yalnızca verilen kaynaklara dayanarak Türkçe, kısa ve dengeli bir özet yaz. " +
                            "Kaynakta olmayan bilgiyi ekleme. İlgili iddiaların sonunda [1], [2] biçiminde kaynak numarası belirt.",
                        systemPrompt = LocalAiEngine.DEFAULT_SYSTEM_PROMPT +
                            " Güncel sorularda web kaynaklarını esas al.",
                        maxTokens = 220
                    )
                } else {
                    "Web aramasında ${results.size} kaynak buldum. Kaynakları aşağıda açabilirsin. Yerel model henüz hazır olmadığı için kaynakları özetleyemedim."
                }
                addAssistantMessage(answer)
                speak(answer)
            }

            fun handleMessage(text: String, forceWebSearch: Boolean = false) {
                val clean = text.trim()
                if (clean.isBlank() || isBusy) return

                messages = messages + PilotChatMessage(isUser = true, text = clean)
                input = ""
                isBusy = true

                scope.launch {
                    try {
                        val action = if (forceWebSearch) {
                            PilotAction.WebSearch(clean)
                        } else {
                            PilotCommandRouter.route(clean)
                        }

                        when (action) {
                            is PilotAction.WebSearch -> performWebSearch(action.query)
                            is PilotAction.Navigate -> {
                                val destination = when (action.destination) {
                                    "Ev" -> homeAddress
                                    "İş" -> workAddress
                                    else -> action.destination
                                }
                                if (destination.isBlank()) {
                                    addAssistantMessage(
                                        if (action.destination == "İş") "Önce EV / İŞ ADRESLERİ bölümünden iş adresini kaydet."
                                        else "Önce EV / İŞ ADRESLERİ bölümünden ev adresini kaydet."
                                    )
                                } else {
                                    addAssistantMessage("${action.destination} için Google Maps açılıyor.")
                                    openNavigation(destination)
                                }
                            }
                            is PilotAction.Dial -> openDialer(action.query)
                            is PilotAction.SendSms -> {
                                val smsIntent = Intent(
                                    Intent.ACTION_SENDTO,
                                    Uri.parse("smsto:${Uri.encode(action.number)}")
                                ).putExtra("sms_body", action.message)
                                runCatching { startActivity(smsIntent) }
                                    .onFailure { addAssistantMessage("SMS uygulaması açılamadı.") }
                            }
                            is PilotAction.ShareMessage -> {
                                addAssistantMessage("Mesaj taslağı açılıyor. Alıcıyı seçip gönderme işlemini uygulamada onayla.")
                                shareMessage(action.app, action.message)
                            }
                            is PilotAction.OpenApp -> openApp(action.app)
                            is PilotAction.MediaControl -> controlMedia(action.command)
                            PilotAction.ReadMessages -> readLatestMessages()
                            is PilotAction.AskAssistant -> {
                                if (localAi.isModelLoaded()) {
                                    val history = messages.dropLast(1).takeLast(6).joinToString("\n") { item ->
                                        val role = if (item.isUser) "Kullanıcı" else "Pilot"
                                        "$role: ${item.text.take(400)}"
                                    }
                                    val contextualPrompt = if (history.isBlank()) {
                                        action.prompt
                                    } else {
                                        "Önceki konuşma:\n$history\n\nYeni kullanıcı mesajı: ${action.prompt}"
                                    }
                                    val answer = localAi.answer(contextualPrompt)
                                    addAssistantMessage(answer)
                                    speak(answer)
                                } else {
                                    addAssistantMessage(
                                        "Yerel model henüz hazır değil. Model indirmesi Wi-Fi bağlantısı bekliyor olabilir. " +
                                            "İstersen WEB ARA düğmesiyle internette arama yapabilirsin."
                                    )
                                }
                            }
                        }
                    } catch (error: Exception) {
                        addAssistantMessage("İşlem tamamlanamadı: ${error.message ?: "bilinmeyen hata"}")
                    } finally {
                        isBusy = false
                    }
                }
            }

            val latestVoiceCommand = rememberUpdatedState<(String) -> Unit> { command ->
                handleMessage(command)
            }

            DisposableEffect(Unit) {
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        when (intent?.action) {
                            PilotVoiceService.ACTION_WAKE_DETECTED -> {
                                isListening = true
                                voiceStatus = "Pilot uyandı. Komutunu dinliyor."
                            }
                            PilotVoiceService.ACTION_VOICE_COMMAND -> {
                                val command = intent.getStringExtra(PilotVoiceService.EXTRA_COMMAND).orEmpty()
                                if (command.isNotBlank()) latestVoiceCommand.value(command)
                            }
                            PilotVoiceService.ACTION_SESSION_CLOSED -> {
                                voiceStatus = "Hey Pilot komutunu bekliyor"
                            }
                            PilotVoiceService.ACTION_LISTENING_STOPPED -> {
                                isListening = false
                                voiceStatus = "Sesli asistan kapalı"
                            }
                            PilotNotificationListenerService.ACTION_MESSAGES_UPDATED -> {
                                notificationAccessEnabled = hasNotificationAccess()
                            }
                        }
                    }
                }

                val filter = IntentFilter().apply {
                    addAction(PilotVoiceService.ACTION_WAKE_DETECTED)
                    addAction(PilotVoiceService.ACTION_VOICE_COMMAND)
                    addAction(PilotVoiceService.ACTION_SESSION_CLOSED)
                    addAction(PilotVoiceService.ACTION_LISTENING_STOPPED)
                    addAction(PilotNotificationListenerService.ACTION_MESSAGES_UPDATED)
                }
                ContextCompat.registerReceiver(
                    this@MainActivity,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                onDispose { runCatching { unregisterReceiver(receiver) } }
            }

            LaunchedEffect(localAi) {
                while (true) {
                    if (localAi.isModelDownloaded() && !localAi.isModelLoaded() && !modelLoadAttempted) {
                        modelLoadAttempted = true
                        modelStatus = "Qwen3 indirildi. Telefonda yükleniyor…"
                        val loaded = runCatching { localAi.loadModel() }.getOrDefault(false)
                        modelStatus = if (loaded) {
                            "Qwen3 0.6B hazır • Çevrimdışı cevap verebilir"
                        } else {
                            "Model yüklenemedi • Cihaz belleğini kontrol et"
                        }
                    } else if (!localAi.isModelDownloaded()) {
                        val state = getSharedPreferences("pilot_local_ai_setup_v2", MODE_PRIVATE)
                            .getString("state", "QUEUED")
                        val workInfo = withContext(Dispatchers.IO) {
                            runCatching {
                                WorkManager.getInstance(applicationContext)
                                    .getWorkInfosForUniqueWork(ModelBootstrapper.WORK_NAME)
                                    .get()
                                    .firstOrNull()
                            }.getOrNull()
                        }
                        val assetName = workInfo?.progress?.getString("assetName")
                        val assetProgress = workInfo?.progress?.getInt("assetProgress", -1) ?: -1
                        modelStatus = when {
                            state == "FAILED" ->
                                "Model kurulumu başarısız • Uygulamayı yeniden açarak tekrar dene"
                            assetName != null && assetProgress >= 0 ->
                                "İndiriliyor: $assetName • %$assetProgress"
                            state == "RUNNING" ->
                                "Yerel modeller indiriliyor • Wi-Fi bağlantısı açık kalmalı"
                            else ->
                                "İlk kurulum bekleniyor • Wi-Fi üzerinden yaklaşık 520 MB"
                        }
                    }
                    notificationAccessEnabled = hasNotificationAccess()
                    delay(3_000)
                }
            }

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { permissions ->
                val microphoneGranted =
                    permissions[Manifest.permission.RECORD_AUDIO] == true ||
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED

                if (microphoneGranted) {
                    startPilotVoiceService()
                    isListening = true
                    voiceStatus = "Türkçe çevrimdışı dinleme başlatılıyor"
                } else {
                    voiceStatus = "Mikrofon izni gerekli"
                }
            }

            val settingsLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) {
                notificationAccessEnabled = hasNotificationAccess()
            }

            PilotTheme {
                PilotHomeScreen(
                    input = input,
                    messages = messages,
                    searchResults = searchResults,
                    modelStatus = modelStatus,
                    voiceStatus = voiceStatus,
                    isListening = isListening,
                    isBusy = isBusy,
                    notificationAccessEnabled = notificationAccessEnabled,
                    readNotificationsAloud = readNotificationsAloud,
                    homeAddress = homeAddress,
                    workAddress = workAddress,
                    onInputChange = { input = it },
                    onSend = { handleMessage(input) },
                    onWebSearch = { handleMessage(input, forceWebSearch = true) },
                    onVoiceToggle = {
                        if (isListening) {
                            stopPilotVoiceService()
                            isListening = false
                            voiceStatus = "Sesli asistan kapalı"
                        } else {
                            val requested = buildList {
                                add(Manifest.permission.RECORD_AUDIO)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    add(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }.toTypedArray()
                            permissionLauncher.launch(requested)
                        }
                    },
                    onOpenResult = { url ->
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    },
                    onOpenNotificationSettings = {
                        settingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    onReadNotificationsAloudChange = { enabled ->
                        readNotificationsAloud = enabled
                        messagePreferences.edit()
                            .putBoolean(PilotNotificationListenerService.KEY_READ_ALOUD, enabled)
                            .apply()
                    },
                    onSaveLocations = { home, work ->
                        homeAddress = home
                        workAddress = work
                        profilePreferences.edit()
                            .putString("home_address", home)
                            .putString("work_address", work)
                            .apply()
                        addAssistantMessage("Ev ve iş adreslerin kaydedildi.")
                    },
                    onOpenDashcam = {
                        runCatching {
                            startActivity(Intent(this@MainActivity, com.mertcan.pilot.camera.DashcamActivity::class.java))
                        }.onFailure { addAssistantMessage("Dashcam açılamadı.") }
                    },
                    onOpenDriverMonitor = {
                        runCatching {
                            startActivity(Intent(this@MainActivity, com.mertcan.pilot.camera.DriverMonitorActivity::class.java))
                        }.onFailure { addAssistantMessage("Sürücü takibi açılamadı.") }
                    }
                )
            }
        }
    }

    private fun hasNotificationAccess(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        return enabled.contains(packageName)
    }

    private fun startPilotVoiceService() {
        val intent = Intent(this, PilotVoiceService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopPilotVoiceService() {
        stopService(Intent(this, PilotVoiceService::class.java))
    }
}
