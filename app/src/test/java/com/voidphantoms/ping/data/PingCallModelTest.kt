package com.voidphantoms.ping.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PingCallModelTest {
    @Test
    fun parsesVoiceCallForGroupChat() {
        val call = PingCall.fromJson(JSONObject("""
            {
              "call_id":"11111111-1111-4111-8111-111111111111",
              "conversation_id":"22222222-2222-4222-8222-222222222222",
              "room_name":"ping-call-11111111-1111-4111-8111-111111111111",
              "initiated_by":"33333333-3333-4333-8333-333333333333",
              "initiator_name":"Alex",
              "media_mode":"voice",
              "status":"active",
              "my_response":"accepted",
              "created_at":"2026-12-03T12:00:00Z"
            }
        """.trimIndent()))

        assertEquals("voice", call.mediaMode)
        assertEquals("active", call.status)
        assertEquals("accepted", call.myResponse)
        assertFalse(call.isVideo)
    }

    @Test
    fun parsesVideoCall() {
        val call = PingCall.fromJson(JSONObject("""
            {"call_id":"id","conversation_id":"chat","room_name":"room",
             "initiated_by":"user","initiator_name":"Sam","media_mode":"video",
             "status":"ringing","my_response":"ringing","created_at":"now"}
        """.trimIndent()))

        assertTrue(call.isVideo)
        assertEquals("Sam", call.initiatorName)
    }

    @Test
    fun parsesCallTokenResponse() {
        val token = PingCallToken.fromJson(JSONObject("""
            {"server_url":"wss://example.livekit.cloud","participant_token":"signed.jwt","room_name":"room"}
        """.trimIndent()))

        assertEquals("wss://example.livekit.cloud", token.serverUrl)
        assertEquals("room", token.roomName)
    }
}
