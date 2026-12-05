package com.example.watchme

import com.example.watchme.agent.tools.AgentTool
import com.example.watchme.agent.tools.ToolDeclaration
import com.example.watchme.agent.tools.ToolExecutionResult
import com.example.watchme.agent.tools.ToolRegistry
import com.google.gson.JsonObject
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryTest {

    private val dummyTool = object : AgentTool {
        override val declaration = ToolDeclaration(
            name = "echo_movie",
            description = "Echoes a movie query",
            properties = emptyMap(),
            required = listOf("query")
        )

        override fun progressLabel(args: JsonObject): String = "Echoing..."

        override suspend fun execute(args: JsonObject): ToolExecutionResult {
            val query = args.get("query").asString
            return ToolExecutionResult(
                success = true,
                payloadJson = """{"query":"$query"}""",
                progressLabel = "Done",
                summary = "Echoed $query"
            )
        }
    }

    @Test
    fun `execute returns UNKNOWN_TOOL when tool is not registered`() = runTest {
        val registry = ToolRegistry(listOf(dummyTool))
        val result = registry.execute("non_existent", JsonObject())

        assertFalse(result.success)
        assertTrue(result.payloadJson.contains("UNKNOWN_TOOL"))
    }

    @Test
    fun `execute returns INVALID_ARGUMENTS when required argument is missing or blank`() = runTest {
        val registry = ToolRegistry(listOf(dummyTool))
        val blankArgs = JsonObject().apply { addProperty("query", "   ") }

        val result = registry.execute("echo_movie", blankArgs)

        assertFalse(result.success)
        assertTrue(result.payloadJson.contains("INVALID_ARGUMENTS"))
    }

    @Test
    fun `execute invokes registered tool when required arguments are present`() = runTest {
        val registry = ToolRegistry(listOf(dummyTool))
        val args = JsonObject().apply { addProperty("query", "Inception") }

        val result = registry.execute("echo_movie", args)

        assertTrue(result.success)
        assertEquals("Echoed Inception", result.summary)
    }
}
