package com.orion.assistant.core

/**
 * Narrow, host-injected boundary for repository operations.
 * No GitHub token, HTTP client, shell access, or credentials live in this CORE
 * contract. A trusted host adapter owns authentication. Model output is untrusted.
 */
enum class OrionGitHubOperation { READ_FILE, READ_CI, REPLACE_FILE_AND_COMMIT, CREATE_BRANCH, OPEN_PULL_REQUEST }

data class OrionGitHubRequest(
    val runId: String,
    val agentId: String,
    val operation: OrionGitHubOperation,
    val branch: String,
    val path: String? = null,
    val patch: String? = null,
    val title: String? = null,
    val body: String? = null,
    val approvalId: String? = null
)

data class OrionGitHubAuditEntry(
    val runId: String,
    val agentId: String,
    val operation: OrionGitHubOperation,
    val branch: String,
    val path: String?,
    val approvalId: String?,
    val allowed: Boolean,
    val resultCode: String,
    val timestampEpochMillis: Long
)

/** Implementations must append durably; they must not rewrite prior entries. */
fun interface OrionGitHubAuditSink {
    fun append(entry: OrionGitHubAuditEntry): Boolean
}

/** Trusted host adapter. Credentials must remain inside its implementation. */
interface OrionGitHubBackend {
    fun readFile(branch: String, path: String): String
    fun readCi(branch: String): String
    /**
     * Must parse the patch, reject multi-file/path-mismatched changes, and
     * enforce the same protected-path policy before creating any Git object.
     */
    fun replaceFileAndCommit(branch: String, path: String, patch: String, idempotencyKey: String): String
    fun createBranch(branch: String, baseBranch: String): String
    fun openPullRequest(headBranch: String, baseBranch: String, title: String, body: String): String
}

/** Human approval verifier. Must bind approvalId to this exact run, agent, action, branch and payload. */
fun interface OrionGitHubApprovalVerifier {
    fun isApproved(approvalId: String, request: OrionGitHubRequest): Boolean
}

data class OrionGitHubResult(
    val success: Boolean,
    val resultCode: String,
    val content: String? = null,
    val reference: String? = null
)

/** Server-side authorization policy. Never rely on model instructions or UI filtering. */
class OrionGitHubAuthorizationPolicy(
    private val maxPatchCharacters: Int = 64_000,
    private val maxBodyCharacters: Int = 8_000
) {
    init {
        require(maxPatchCharacters in 1..128_000)
        require(maxBodyCharacters in 1..16_000)
    }

    fun validate(request: OrionGitHubRequest): String? {
        if (!request.runId.matches(RUN_ID)) return "invalid_run_id"
        val role = OrionAgentOrganization.agent(request.agentId) ?: return "unknown_agent"
        if (!isSafeBranch(request.branch)) return "branch_not_allowed"

        when (request.operation) {
            OrionGitHubOperation.READ_FILE -> {
                val path = request.path ?: return "path_required"
                if (!isAllowedPath(path)) return "path_not_allowed"
            }
            OrionGitHubOperation.READ_CI -> Unit
            OrionGitHubOperation.REPLACE_FILE_AND_COMMIT -> {
                if (role.teamId == "qa-01") return "qa_write_forbidden"
                if (request.approvalId.isNullOrBlank()) return "approval_required"
                val path = request.path ?: return "path_required"
                if (!isAllowedPath(path)) return "path_not_allowed"
                val patch = request.patch ?: return "patch_required"
                if (patch.isBlank() || patch.length > maxPatchCharacters) return "patch_size_invalid"
                if (patch.contains("\u0000")) return "patch_invalid"
            }
            OrionGitHubOperation.CREATE_BRANCH -> {
                if (role.teamId == "qa-01") return "qa_write_forbidden"
                if (request.approvalId.isNullOrBlank()) return "approval_required"
                if (!request.branch.startsWith("feature/") && !request.branch.startsWith("agent/")) {
                    return "branch_not_allowed"
                }
            }
            OrionGitHubOperation.OPEN_PULL_REQUEST -> {
                if (role.teamId == "qa-01") return "qa_write_forbidden"
                if (request.approvalId.isNullOrBlank()) return "approval_required"
                val title = request.title ?: return "title_required"
                val body = request.body ?: return "body_required"
                if (title.isBlank() || title.length > 160 || body.length > maxBodyCharacters) {
                    return "pull_request_content_invalid"
                }
            }
        }
        return null
    }

    fun isSafeBranch(branch: String): Boolean =
        branch.length in 3..120 &&
            !branch.equals("main", true) &&
            !branch.equals("master", true) &&
            !branch.startsWith("release/", true) &&
            !branch.startsWith("production/", true) &&
            !branch.contains("..") &&
            !branch.contains("@{") &&
            !branch.contains("//") &&
            !branch.endsWith("/") &&
            !branch.endsWith(".") &&
            branch.split("/").none { it.isBlank() || it.startsWith(".") || it.endsWith(".lock") } &&
            BRANCH.matches(branch)

    fun isAllowedPath(path: String): Boolean {
        if (path.isBlank() || path.length > 240 || path.startsWith("/") ||
            path.startsWith("\\") || path.contains("\\") || path.contains("\u0000")
        ) return false
        val segments = path.split("/")
        if (segments.any { it.isBlank() || it == "." || it == ".." }) return false
        val lower = path.lowercase()
        if (segments.any { it.startsWith(".") } ||
            lower.startsWith(".github/") || lower.startsWith("gradle/") ||
            lower.contains("keystore") || lower.contains("secret") ||
            lower.contains("credential") || lower.endsWith(".jks") ||
            lower.endsWith(".keystore") || lower.endsWith(".pem") ||
            lower.endsWith(".key") || lower.endsWith(".properties") ||
            lower.endsWith(".yml") || lower.endsWith(".yaml") ||
            lower.endsWith(".toml") || lower.endsWith(".lock")
        ) return false
        return lower.endsWith(".kt") || lower.endsWith(".java") ||
            lower.endsWith(".md") || lower.endsWith(".txt")
    }

    private companion object {
        val RUN_ID = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{7,95}")
        val BRANCH = Regex("(feature|agent)/[a-zA-Z0-9][a-zA-Z0-9._/-]{1,110}")
    }
}

/**
 * Executes policy-approved requests. The approval verifier is a trusted host
 * dependency, not a boolean supplied by an agent. A failed pre-operation audit
 * write blocks the operation. Audit records omit patch and file contents.
 */
class OrionGitHubToolGateway(
    private val backend: OrionGitHubBackend,
    private val policy: OrionGitHubAuthorizationPolicy,
    private val audit: OrionGitHubAuditSink,
    private val approvalVerifier: OrionGitHubApprovalVerifier = OrionGitHubApprovalVerifier { _, _ -> false },
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    private val baseBranch: String = "integration/orion-nine-workstreams-final-20261214"
) {
    fun execute(request: OrionGitHubRequest): OrionGitHubResult {
        val denied = policy.validate(request)
        if (denied != null) {
            record(request, false, denied)
            return OrionGitHubResult(false, denied)
        }
        if (requiresApproval(request.operation)) {
            val approvalId = request.approvalId!!
            if (!runCatching { approvalVerifier.isApproved(approvalId, request) }.getOrDefault(false)) {
                record(request, false, "approval_invalid")
                return OrionGitHubResult(false, "approval_invalid")
            }
        }
        if (!record(request, true, "requested")) {
            return OrionGitHubResult(false, "audit_unavailable")
        }

        return try {
            val result = when (request.operation) {
                OrionGitHubOperation.READ_FILE ->
                    OrionGitHubResult(true, "read_ok", content = backend.readFile(request.branch, request.path!!))
                OrionGitHubOperation.READ_CI ->
                    OrionGitHubResult(true, "ci_read_ok", content = backend.readCi(request.branch))
                OrionGitHubOperation.REPLACE_FILE_AND_COMMIT ->
                    OrionGitHubResult(true, "file_replaced_committed",
                        reference = backend.replaceFileAndCommit(request.branch, request.path!!, request.patch!!, "${request.runId}:${request.path}"))
                OrionGitHubOperation.CREATE_BRANCH ->
                    OrionGitHubResult(true, "branch_created",
                        reference = backend.createBranch(request.branch, baseBranch))
                OrionGitHubOperation.OPEN_PULL_REQUEST ->
                    OrionGitHubResult(true, "pull_request_opened",
                        reference = backend.openPullRequest(request.branch, baseBranch, request.title!!, request.body!!))
            }
            if (!record(request, true, result.resultCode)) {
                OrionGitHubResult(false, "audit_result_unavailable")
            } else result
        } catch (_: Exception) {
            record(request, false, "backend_operation_failed")
            OrionGitHubResult(false, "backend_operation_failed")
        }
    }

    private fun requiresApproval(operation: OrionGitHubOperation): Boolean =
        operation == OrionGitHubOperation.REPLACE_FILE_AND_COMMIT ||
            operation == OrionGitHubOperation.CREATE_BRANCH ||
            operation == OrionGitHubOperation.OPEN_PULL_REQUEST

    private fun record(request: OrionGitHubRequest, allowed: Boolean, code: String): Boolean =
        runCatching {
            audit.append(
                OrionGitHubAuditEntry(
                    runId = request.runId,
                    agentId = request.agentId,
                    operation = request.operation,
                    branch = request.branch,
                    path = request.path,
                    approvalId = request.approvalId,
                    allowed = allowed,
                    resultCode = code,
                    timestampEpochMillis = nowEpochMillis()
                )
            )
        }.getOrDefault(false)
}
