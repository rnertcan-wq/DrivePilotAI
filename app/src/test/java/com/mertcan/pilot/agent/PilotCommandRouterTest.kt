package com.mertcan.pilot.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PilotCommandRouterTest {

    @Test
    fun webSearchCommandExtractsQuery() {
        val action = PilotCommandRouter.route("İnternette ara: Antalya hava durumu")
        assertTrue(action is PilotAction.WebSearch)
        assertEquals("Antalya hava durumu", (action as PilotAction.WebSearch).query)
    }

    @Test
    fun navigationCommandKeepsWholeDestination() {
        val action = PilotCommandRouter.route("Yol tarifi Hatay Antakya")
        assertTrue(action is PilotAction.Navigate)
        assertEquals("Hatay Antakya", (action as PilotAction.Navigate).destination)
    }

    @Test
    fun homeShortcutUsesSavedHomeLabel() {
        val action = PilotCommandRouter.route("Eve git")
        assertEquals(PilotAction.Navigate("Ev"), action)
    }

    @Test
    fun whatsappMessageExtractsBody() {
        val action = PilotCommandRouter.route("WhatsApp'tan mesaj gönder: Merhaba, geliyorum")
        assertTrue(action is PilotAction.ShareMessage)
        assertEquals(MessagingApp.WHATSAPP, (action as PilotAction.ShareMessage).app)
        assertEquals("Merhaba, geliyorum", action.message)
    }

    @Test
    fun telegramMessageExtractsBody() {
        val action = PilotCommandRouter.route("Telegram mesaj gönder: Toplantı başladı")
        assertTrue(action is PilotAction.ShareMessage)
        assertEquals(MessagingApp.TELEGRAM, (action as PilotAction.ShareMessage).app)
        assertEquals("Toplantı başladı", action.message)
    }

    @Test
    fun smsCommandExtractsNumberAndBody() {
        val action = PilotCommandRouter.route("SMS gönder 05551234567: Merhaba")
        assertTrue(action is PilotAction.SendSms)
        assertEquals("05551234567", (action as PilotAction.SendSms).number)
        assertEquals("Merhaba", action.message)
    }

    @Test
    fun mediaAndMessageReadCommandsAreRecognized() {
        assertEquals(
            PilotAction.MediaControl(MediaCommand.NEXT),
            PilotCommandRouter.route("Sonraki şarkı")
        )
        assertEquals(PilotAction.ReadMessages, PilotCommandRouter.route("Son mesajları oku"))
    }
}
