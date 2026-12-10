package com.barlog.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiParsingTest {
    @Test
    fun parsesAuthResponseAndUser() {
        val json = """
            {
              "token": "jwt.abc.123",
              "user": {
                "userId": 42,
                "email": "alex@barlog.dev",
                "displayName": "Alex",
                "preferredUnit": "kg",
                "hasPassword": true
              }
            }
        """.trimIndent()

        val parsed = barLogJson.decodeFromString<AuthResponse>(json)
        assertEquals("jwt.abc.123", parsed.token)
        assertEquals(42L, parsed.user.userId)
        assertEquals("Alex", parsed.user.displayName)
    }

    @Test
    fun parsesErrorBodyAndVideoAnalysis() {
        val errJson = """{"message":"Invalid credentials","status":401}"""
        val err = barLogJson.decodeFromString<ApiErrorBody>(errJson)
        assertEquals("Invalid credentials", err.message)
        assertEquals(401, err.status)

        val setJson = """
            {
              "id": 9,
              "sessionId": 3,
              "sessionDate": "2026-12-10",
              "exerciseId": 1,
              "exerciseName": "Pull-Up",
              "setNumber": 1,
              "reps": 8,
              "progression": "Strict",
              "weightKg": 0.0,
              "rpe": 8,
              "sets": 1,
              "exerciseType": "PULL_UP",
              "hold": false,
              "video": {
                "id": 77,
                "status": "COMPLETED",
                "fileName": "pullup.mp4",
                "durationSeconds": 18,
                "analysis": {
                  "overall": "GOOD",
                  "repsDetected": 8,
                  "partialReps": 1,
                  "summary": "Solid lockout",
                  "items": [
                    {"type": "POSITIVE", "t": "0:03", "text": "Full chin clearance"}
                  ]
                }
              }
            }
        """.trimIndent()

        val set = barLogJson.decodeFromString<WorkoutSet>(setJson)
        assertNotNull(set.video)
        val analysis = set.video?.parsedAnalysis()
        assertNotNull(analysis)
        assertEquals("GOOD", analysis?.overall)
        assertEquals(8, analysis?.repsDetected)
        assertEquals(1, analysis?.items?.size)
        assertTrue(failureReasonMessage("POOR_LIGHTING").contains("too dark"))
    }
}
