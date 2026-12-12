package com.barlog.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixtures mirror the real Spring DTOs: UUID ids, KG/LB units, Double durations and hold times. */
class ApiParsingTest {
    @Test
    fun parsesAuthResponseWithUuidUser() {
        val json = """
            {
              "token": "jwt.abc.123",
              "user": {
                "userId": "0f8fad5b-d9cb-469f-a165-70867728950e",
                "googleId": null,
                "email": "alex@barlog.dev",
                "displayName": "Alex",
                "role": "PRACTITIONER",
                "preferredUnit": "LB",
                "createdAt": "2026-12-01T08:00:00Z",
                "hasPassword": true
              }
            }
        """.trimIndent()

        val parsed = barLogJson.decodeFromString<AuthResponse>(json)
        assertEquals("jwt.abc.123", parsed.token)
        assertEquals("0f8fad5b-d9cb-469f-a165-70867728950e", parsed.user.userId)
        assertEquals("LB", parsed.user.preferredUnit)
    }

    @Test
    fun parsesSetWithVideoAndAnalysis() {
        val setJson = """
            {
              "id": "7c9e6679-7425-40de-944b-e07fc1f90ae7",
              "sessionId": "16fd2706-8baf-433b-82eb-8c7fada847da",
              "sessionDate": "2026-12-10T09:15:00Z",
              "exerciseId": 1,
              "exerciseName": "Pull-Up",
              "setNumber": 1,
              "reps": 8,
              "progression": "Strict",
              "weightKg": 2.5,
              "rpe": 8,
              "notes": "",
              "sets": 1,
              "exerciseType": "PULL_UP",
              "hold": false,
              "perSet": [8],
              "video": {
                "id": "a3bb189e-8bf9-3888-9912-ace4e6543002",
                "status": "COMPLETED",
                "fileName": "pullup.mp4",
                "durationSeconds": 18.4,
                "analysis": {
                  "status": "COMPLETED",
                  "overall": "GOOD",
                  "repsDetected": 8,
                  "partialReps": 1,
                  "holdSeconds": null,
                  "summary": "Solid lockout",
                  "items": [{"type": "POSITIVE", "t": "0:03", "text": "Full chin clearance"}],
                  "repEvents": [{"t": 3.1, "counted": true}],
                  "metrics": {"minAngle": 41.2}
                }
              }
            }
        """.trimIndent()

        val set = barLogJson.decodeFromString<WorkoutSet>(setJson)
        assertEquals("16fd2706-8baf-433b-82eb-8c7fada847da", set.sessionId)
        assertEquals(18.4, set.video?.durationSeconds!!, 0.001)
        val analysis = set.video?.parsedAnalysis()
        assertNotNull(analysis)
        assertEquals("GOOD", analysis?.overall)
        assertEquals(8, analysis?.repsDetected)
        assertNull(analysis?.holdSeconds)
        assertEquals(1, analysis?.items?.size)
    }

    @Test
    fun holdAnalysisKeepsFractionalSeconds() {
        val video = barLogJson.decodeFromString<VideoDto>(
            """{"id":"a3bb189e-8bf9-3888-9912-ace4e6543002","status":"COMPLETED",
               "analysis":{"overall":"GOOD","repsDetected":0,"holdSeconds":12.6,"summary":"12.6-second hold","items":[]}}"""
        )
        assertEquals(12.6, video.parsedAnalysis()?.holdSeconds!!, 0.001)
    }

    @Test
    fun parsesErrorBodyAndFailureText() {
        val err = barLogJson.decodeFromString<ApiErrorBody>("""{"message":"Invalid credentials","status":401}""")
        assertEquals("Invalid credentials", err.message)
        assertTrue(failureReasonMessage("POOR_LIGHTING").contains("too dark"))
    }

    @Test
    fun formatsWeightInEitherUnit() {
        assertEquals("BW", formatWeight(0.0, "KG"))
        assertEquals("+10 kg", formatWeight(10.0, "KG"))
        assertEquals("+22 lb", formatWeight(10.0, "LB"))
    }
}
