package com.mertcan.pilot.agent

import java.util.Locale

sealed interface PilotAction {
    data class WebSearch(val query: String) : PilotAction
    data class Navigate(val destination: String) : PilotAction
    data class Dial(val query: String) : PilotAction
    data class SendSms(val number: String, val message: String) : PilotAction
    data class ShareMessage(val app: MessagingApp, val message: String) : PilotAction
    data class OpenApp(val app: TargetApp) : PilotAction
    data class MediaControl(val command: MediaCommand) : PilotAction
    data object ReadMessages : PilotAction
    data class AskAssistant(val prompt: String) : PilotAction
}

enum class MessagingApp { WHATSAPP, TELEGRAM }
enum class TargetApp { SPOTIFY, YOUTUBE_MUSIC, GOOGLE_MAPS, BLUETOOTH_SETTINGS }
enum class MediaCommand { PLAY, PAUSE, NEXT, PREVIOUS }

object PilotCommandRouter {
    fun route(input: String): PilotAction {
        val raw = input.trim()
        val normalized = normalize(raw)

        val webPrefix = listOf(
            "internette ara", "webde ara", "web aramasi yap",
            "internetten arastir", "webde arastir", "google'da ara",
            "internette arastir", "arama yap"
        )
        webPrefix.firstOrNull { normalized.startsWith(it) }?.let { prefix ->
            val query = raw.drop(prefix.length).trim().trimStart(':', '-', ' ')
            if (query.isNotBlank()) return PilotAction.WebSearch(query)
        }

        val navigationPrefixes = listOf(
            "navigasyon ", "yol tarifi ", "beni gotur ", "rota olustur "
        )
        navigationPrefixes.firstOrNull { normalized.startsWith(it) }?.let { prefix ->
            val destination = raw.drop(prefix.length).trim()
            if (destination.isNotBlank()) return PilotAction.Navigate(destination)
        }

        if (normalized.startsWith("eve gotur") || normalized == "eve git") {
            return PilotAction.Navigate("Ev")
        }
        if (normalized.startsWith("ise gotur") || normalized == "ise git") {
            return PilotAction.Navigate("İş")
        }

        if (normalized.startsWith("sms gonder") || normalized.startsWith("sms yaz")) {
            val payload = raw.substringAfter(' ', "").substringAfter(' ', "").trim()
            val parts = payload.split(':', limit = 2)
            if (parts.size == 2) {
                val number = parts[0].filter { it.isDigit() || it == '+' }
                val message = parts[1].trim()
                if (number.length >= 7 && message.isNotBlank()) {
                    return PilotAction.SendSms(number, message)
                }
            }
        }

        if (normalized.startsWith("whatsapp") && containsSendVerb(normalized)) {
            val message = extractMessage(raw, normalized).ifBlank { raw }
            return PilotAction.ShareMessage(MessagingApp.WHATSAPP, message)
        }

        if (normalized.startsWith("telegram") && containsSendVerb(normalized)) {
            val message = extractMessage(raw, normalized).ifBlank { raw }
            return PilotAction.ShareMessage(MessagingApp.TELEGRAM, message)
        }

        if (normalized.contains("son mesajlari oku") || normalized.contains("mesajlarimi oku")) {
            return PilotAction.ReadMessages
        }

        if (normalized.contains("muzigi durdur") || normalized.contains("muzigi kapat")) {
            return PilotAction.MediaControl(MediaCommand.PAUSE)
        }
        if (normalized.contains("muzigi baslat") || normalized.contains("muzigi oynat")) {
            return PilotAction.MediaControl(MediaCommand.PLAY)
        }
        if (normalized.contains("sonraki sarki") || normalized.contains("diger sarki")) {
            return PilotAction.MediaControl(MediaCommand.NEXT)
        }
        if (normalized.contains("onceki sarki")) {
            return PilotAction.MediaControl(MediaCommand.PREVIOUS)
        }

        if (normalized.startsWith("ara ") || normalized.startsWith("telefon et ")) {
            val query = raw.substringAfter(' ').trim()
            if (query.isNotBlank()) return PilotAction.Dial(query)
        }

        if (normalized.contains("bluetooth ac") || normalized.contains("araca baglan")) {
            return PilotAction.OpenApp(TargetApp.BLUETOOTH_SETTINGS)
        }

        if (normalized.contains("spotify ac") || normalized == "spotify") {
            return PilotAction.OpenApp(TargetApp.SPOTIFY)
        }
        if (normalized.contains("youtube music ac") || normalized == "youtube music") {
            return PilotAction.OpenApp(TargetApp.YOUTUBE_MUSIC)
        }
        if (normalized.contains("haritayi ac") || normalized == "google maps") {
            return PilotAction.OpenApp(TargetApp.GOOGLE_MAPS)
        }

        return PilotAction.AskAssistant(raw)
    }

    private fun containsSendVerb(value: String): Boolean =
        listOf("gonder", "yolla", "mesaj yaz", "mesaj gonder").any(value::contains)

    private fun extractMessage(raw: String, normalized: String): String {
        val markers = listOf("mesaj gonder", "mesaj yaz", "gonder", "yolla")
        val marker = markers.firstOrNull { normalized.contains(it) } ?: return raw
        val index = normalized.indexOf(marker)
        return raw.drop(index + marker.length).trim().trimStart(':', '-', ' ')
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.forLanguageTag("tr-TR"))
            .replace('ı', 'i')
            .replace('İ', 'i')
            .replace('ş', 's')
            .replace('ğ', 'g')
            .replace('ü', 'u')
            .replace('ö', 'o')
            .replace('ç', 'c')
}
