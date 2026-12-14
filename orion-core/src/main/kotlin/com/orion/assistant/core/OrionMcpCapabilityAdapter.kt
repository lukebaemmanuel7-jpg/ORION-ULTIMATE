package com.orion.assistant.core

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Host-provided transport for a pre-approved MCP server.
 *
 * Implementations own protocol framing and transport security. The CORE never
 * accepts arbitrary server URLs, starts subprocesses, or discovers servers.
 * The deadline is mandatory and implementations must stop waiting at it.
 */
fun interface OrionMcpTransport {
    fun call(
        serverId: String,
        toolName: String,
        arguments: Map<String, String>,
        deadlineEpochMillis: Long
    ): Map<String, String>
}

data class OrionMcpToolDefinition(
    val name: String,
    val title: String,
    val requiredPermissions: Set<OrionCapabilityPermission> = emptySet(),
    val destructive: Boolean = false
)

data class OrionMcpServerDefinition(
    val id: String,
    val tools: List<OrionMcpToolDefinition>
)

data class OrionMcpRegistrationResult(
    val registeredCapabilityIds: List<String>,
    val rejectedToolNames: List<String>
)

/**
 * Narrow MCP-to-CORE adapter.
 *
 * Server definitions must come from host configuration/approval. Every tool
 * is exposed as a normal ORION capability, so permission checks, one-shot
 * destructive confirmations and durable audit remain centralized in the
 * existing capability registry.
 */
class OrionMcpCapabilityAdapter(
    private val registry: OrionCapabilityRegistry,
    private val transport: OrionMcpTransport,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    private val callTimeoutMillis: Long = 15_000L,
    private val maxToolsPerServer: Int = 64
) {
    init {
        require(callTimeoutMillis in 100L..120_000L)
        require(maxToolsPerServer in 1..256)
    }

    private fun callWithDeadline(serverId: String, toolName: String, arguments: Map<String, String>): Map<String, String> {
        val deadline = Math.addExact(nowEpochMillis(), callTimeoutMillis)
        val remainingMillis = deadline - nowEpochMillis()
        if (remainingMillis <= 0L) throw TimeoutException("MCP deadline expired before dispatch.")
        val future = transportExecutor.submit(Callable { transport.call(serverId, toolName, arguments.toMap(), deadline) })
        return try {
            future.get(remainingMillis, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            throw TimeoutException("MCP transport exceeded its configured deadline.")
        } catch (failure: ExecutionException) {
            throw (failure.cause ?: failure)
        }
    }

    fun registerApprovedServer(
        server: OrionMcpServerDefinition
    ): OrionMcpRegistrationResult {
        if (!server.id.matches(Regex("[a-z][a-z0-9_-]{0,31}"))) {
            return OrionMcpRegistrationResult(emptyList(), server.tools.map { it.name })
        }

        val registered = mutableListOf<String>()
        val rejected = mutableListOf<String>()
        if (server.tools.size > maxToolsPerServer) {
            return OrionMcpRegistrationResult(
                emptyList(),
                server.tools.map { it.name }
            )
        }

        val seen = mutableSetOf<String>()
        server.tools.forEach { tool ->
            val normalizedName = tool.name.lowercase()
            val capabilityId = "mcp.${server.id}.$normalizedName"
            val valid = tool.name.matches(Regex("[A-Za-z][A-Za-z0-9_.-]{0,63}")) &&
                tool.title.isNotBlank() &&
                tool.title.length <= 128 &&
                seen.add(normalizedName)

            if (!valid) {
                rejected += tool.name
            } else {
                val accepted = registry.register(
                    OrionCapabilityDescriptor(
                        id = capabilityId,
                        title = "MCP · ${tool.title}",
                        requiredPermissions = tool.requiredPermissions.toSet(),
                        destructive = tool.destructive
                    )
                ) { arguments ->
                    callWithDeadline(server.id, tool.name, arguments.toMap())
                }
                if (accepted) registered += capabilityId else rejected += tool.name
            }
        }
        return OrionMcpRegistrationResult(registered, rejected)
    }

    companion object {
        // Bounded daemon workers prevent an uncooperative host transport from
        // blocking CORE indefinitely or creating an unbounded number of threads.
        private val transportExecutor = ThreadPoolExecutor(
            0, 4, 30L, TimeUnit.SECONDS, SynchronousQueue(),
            { runnable -> Thread(runnable, "orion-mcp-transport").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy()
        )
    }
}
