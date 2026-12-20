package com.example.watchme

import com.example.watchme.agent.tools.AgentTool
import com.example.watchme.agent.tools.ToolDeclaration
import com.example.watchme.agent.tools.ToolExecutionResult
import com.example.watchme.agent.tools.ToolPropertySpec
import com.example.watchme.agent.tools.ToolRegistry
import com.google.gson.JsonObject
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class ToolRegistryMockitoTest {

    @Test
    fun execute_dispatchesToMockedToolWhenRequiredArgsPresent() = runTest {
        val mockTool = mock(AgentTool::class.java)
        val declaration = ToolDeclaration(
            name = "search_movies",
            description = "Search movies by query",
            properties = mapOf("query" to ToolPropertySpec("string", "Search query")),
            required = listOf("query")
        )
        val args = JsonObject().apply { addProperty("query", "Inception") }
        val expectedResult = ToolExecutionResult(
            success = true,
            payloadJson = """{"results":["Inception"]}""",
            progressLabel = "Searching movies...",
            summary = "Found 1 movie"
        )

        `when`(mockTool.declaration).thenReturn(declaration)
        `when`(mockTool.execute(args)).thenReturn(expectedResult)

        val registry = ToolRegistry(listOf(mockTool))
        val actual = registry.execute("search_movies", args)

        assertTrue(actual.success)
        assertEquals(expectedResult.payloadJson, actual.payloadJson)
        verify(mockTool).execute(args)
    }

    @Test
    fun execute_doesNotInvokeMockedToolWhenRequiredArgMissing() = runTest {
        val mockTool = mock(AgentTool::class.java)
        val declaration = ToolDeclaration(
            name = "search_movies",
            description = "Search movies by query",
            properties = mapOf("query" to ToolPropertySpec("string", "Search query")),
            required = listOf("query")
        )
        val emptyArgs = JsonObject()

        `when`(mockTool.declaration).thenReturn(declaration)
        `when`(mockTool.progressLabel(emptyArgs)).thenReturn("Searching movies...")

        val registry = ToolRegistry(listOf(mockTool))
        val actual = registry.execute("search_movies", emptyArgs)

        assertFalse(actual.success)
        assertTrue(actual.payloadJson.contains("INVALID_ARGUMENTS"))
        verify(mockTool, never()).execute(emptyArgs)
    }
}
