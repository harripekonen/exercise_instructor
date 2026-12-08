package com.exerciseinstructor

import com.exerciseinstructor.data.Equipment
import com.exerciseinstructor.data.Exercise
import com.exerciseinstructor.data.YouTubeUrlParser
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogAndUrlParserTest {

    @Test
    fun `parses standard youtube watch, shorts, youtu-be, and timestamps`() {
        val watch = YouTubeUrlParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1m30s")
        assertNotNull(watch)
        assertEquals("dQw4w9WgXcQ", watch!!.videoId)
        assertEquals(90, watch.startSeconds)

        val shortUrl = YouTubeUrlParser.parse("https://youtu.be/abcDEF12345?t=45")
        assertNotNull(shortUrl)
        assertEquals("abcDEF12345", shortUrl!!.videoId)
        assertEquals(45, shortUrl.startSeconds)

        val shorts = YouTubeUrlParser.parse("https://www.youtube.com/shorts/ZyX98765432")
        assertNotNull(shorts)
        assertEquals("ZyX98765432", shorts!!.videoId)
        assertEquals(0, shorts.startSeconds)

        val bareId = YouTubeUrlParser.parse("abcDEF12345")
        assertNotNull(bareId)
        assertEquals("abcDEF12345", bareId!!.videoId)

        assertNull(YouTubeUrlParser.parse("not-a-valid-link"))
    }

    @Test
    fun `default exercises asset deserializes cleanly and covers all home equipment`() {
        val candidatePaths = listOf(
            File("src/main/assets/default_exercises.json"),
            File("app/src/main/assets/default_exercises.json")
        )
        val jsonFile = candidatePaths.firstOrNull { it.exists() }
        assertNotNull("default_exercises.json should exist", jsonFile)

        val json = Json { ignoreUnknownKeys = true }
        val exercises = json.decodeFromString<List<Exercise>>(jsonFile!!.readText())

        assertTrue("Expected at least 30 curated exercises", exercises.size >= 30)
        assertEquals(
            "Exercise IDs must be unique",
            exercises.size,
            exercises.map { it.id }.toSet().size
        )

        val coveredEquipment = exercises.map { it.equipment }.toSet()
        Equipment.entries.forEach { eq ->
            assertTrue("Missing exercises for $eq", eq in coveredEquipment)
        }

        exercises.forEach { ex ->
            assertTrue("Duration should be positive for ${ex.id}", ex.durationSeconds in 30..300)
            assertTrue("Cues should not be empty for ${ex.id}", ex.cues.isNotEmpty())
            assertTrue("Search query should not be blank for ${ex.id}", ex.youtubeSearchQuery.isNotBlank())
        }
    }
}
