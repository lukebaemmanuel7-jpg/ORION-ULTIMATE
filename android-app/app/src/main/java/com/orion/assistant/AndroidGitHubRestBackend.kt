package com.orion.assistant

import android.util.Base64
import com.orion.assistant.core.OrionGitHubBackend
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Supplies a short-lived, repository-scoped GitHub token from a trusted host.
 *
 * Implementations must keep credentials in Android Keystore-backed storage
 * (or fetch short-lived credentials from a trusted broker). Never expose the
 * token to model prompts, task payloads, logs, analytics, or UI.
 */
fun interface OrionGitHubCredentialProvider {
    fun accessToken(): String?
}

/**
 * GitHub REST adapter for the narrow CORE gateway contract.
 *
 * This class deliberately has no token persistence. The application must
 * inject a secure credential provider. It only talks to api.github.com over
 * HTTPS, refuses redirects, bounds response sizes, and never returns error
 * response bodies (which might contain sensitive information).
 *
 * REPLACE_FILE_AND_COMMIT accepts one strict JSON envelope:
 * {"format":"ORION_FILE_REPLACEMENT_V1","path":"...","expectedBlobSha":"...","content":"..."}
 * expectedBlobSha may be omitted only when creating a new file.
 */
class AndroidGitHubRestBackend(
    private val credentials: OrionGitHubCredentialProvider,
    private val writeAttemptLedger: OrionGitHubWriteAttemptLedger,
    private val owner: String = "lukebaemmanuel7-jpg",
    private val repository: String = "ORION-ULTIMATE",
    private val maxResponseBytes: Int = 512 * 1024,
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 12_000
) : OrionGitHubBackend {

    init {
        require(owner.matches(Regex("[A-Za-z0-9-]{1,39}")))
        require(repository.matches(Regex("[A-Za-z0-9_.-]{1,100}")))
        require(maxResponseBytes in 1_024..2_097_152)
        require(connectTimeoutMs in 1_000..30_000)
        require(readTimeoutMs in 1_000..30_000)
    }

    override fun readFile(branch: String, path: String): String {
        requireSafeBranch(branch)
        requireSafePath(path)
        val json = request(
            "GET",
            "/contents/${encodePath(path)}?ref=${encode(branch)}"
        )
        require(json.optString("encoding") == "base64") { "unsupported_content_encoding" }
        val encoded = json.optString("content").replace("\n", "").replace("\r", "")
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        require(bytes.size <= maxResponseBytes) { "github_file_too_large" }
        return String(bytes, StandardCharsets.UTF_8)
    }

    override fun readCi(branch: String): String {
        requireSafeBranch(branch)
        val json = request(
            "GET",
            "/actions/runs?branch=${encode(branch)}&per_page=20"
        )
        val runs = json.optJSONArray("workflow_runs")
        val result = JSONObject()
        result.put("total_count", json.optInt("total_count"))
        result.put("workflow_runs", runs ?: org.json.JSONArray())
        return result.toString()
    }

    override fun replaceFileAndCommit(
        branch: String,
        path: String,
        patch: String,
        idempotencyKey: String
    ): String {
        requireSafeBranch(branch)
        requireSafePath(path)
        require(idempotencyKey.length in 8..256) { "invalid_idempotency_key" }
        require(patch.toByteArray(StandardCharsets.UTF_8).size <= 256 * 1024) {
            "patch_payload_too_large"
        }

        val envelope = JSONObject(patch)
        require(envelope.optString("format") == "ORION_FILE_REPLACEMENT_V1") {
            "unsupported_patch_format"
        }
        require(envelope.optString("path") == path) { "patch_path_mismatch" }
        val content = envelope.optString("content", "")
        require(content.toByteArray(StandardCharsets.UTF_8).size <= 256 * 1024) {
            "replacement_content_too_large"
        }
        require(!content.contains('\\u0000')) { "replacement_content_invalid" }
        val expectedSha = envelope.optString("expectedBlobSha").takeIf { it.isNotBlank() }
        if (expectedSha != null) {
            require(expectedSha.matches(Regex("[a-fA-F0-9]{40}"))) { "invalid_expected_blob_sha" }
        }
        val fingerprint = sha256(
            JSONObject()
                .put("branch", branch)
                .put("path", path)
                .put("content", content)
                .put("expectedBlobSha", expectedSha ?: JSONObject.NULL)
                .toString()
        )
        return performIdempotentWrite(idempotencyKey, fingerprint) { token ->
            val payload = JSONObject()
                .put("message", "ORION agent change (${sha256(idempotencyKey).take(24)})")
                .put("content", Base64.encodeToString(content.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP))
                .put("branch", branch)
            if (expectedSha != null) payload.put("sha", expectedSha)
            val response = request("PUT", "/contents/${encodePath(path)}", payload, token)
            val commit = response.optJSONObject("commit")
                ?: throw IllegalStateException("github_commit_missing")
            commit.optString("html_url").takeIf { it.startsWith("https://github.com/") }
                ?: throw IllegalStateException("github_commit_reference_invalid")
        }
    }

    override fun createBranch(branch: String, baseBranch: String): String {
        requireSafeBranch(branch)
        requireSafeBranch(baseBranch, allowPinnedIntegrationBase = true)
        require(branch.startsWith("feature/") || branch.startsWith("agent/")) {
            "branch_not_allowed"
        }
        val fingerprint = sha256(JSONObject().put("branch", branch).put("baseBranch", baseBranch).toString())
        return performIdempotentWrite("create-branch:$branch", fingerprint) { token ->
            val base = request("GET", "/git/ref/heads/${encodePath(baseBranch)}", accessToken = token)
            val objectSha = base.optJSONObject("object")?.optString("sha")
                ?.takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) }
                ?: throw IllegalStateException("github_base_sha_missing")
            val payload = JSONObject()
                .put("ref", "refs/heads/$branch")
                .put("sha", objectSha)
            val response = request("POST", "/git/refs", payload, token)
            response.optString("ref").takeIf { it == "refs/heads/$branch" }
                ?: throw IllegalStateException("github_branch_reference_invalid")
        }
    }

    override fun openPullRequest(
        headBranch: String,
        baseBranch: String,
        title: String,
        body: String
    ): String {
        requireSafeBranch(headBranch)
        requireSafeBranch(baseBranch, allowPinnedIntegrationBase = true)
        require(headBranch.startsWith("feature/") || headBranch.startsWith("agent/")) {
            "branch_not_allowed"
        }
        require(title.isNotBlank() && title.length <= 160)
        require(body.length <= 8_000)
        val payload = JSONObject()
            .put("title", title)
            .put("head", headBranch)
            .put("base", baseBranch)
            .put("body", body)
            .put("draft", true)
        val fingerprint = sha256(payload.toString())
        return performIdempotentWrite("open-pr:${fingerprint}", fingerprint) { token ->
            val response = request("POST", "/pulls", payload, token)
            response.optString("html_url").takeIf {
                it.startsWith("https://github.com/$owner/$repository/pull/")
            } ?: throw IllegalStateException("github_pr_reference_invalid")
        }
    }


    /**
     * All repository writes share the same durable idempotency ledger. A lost
     * response leaves OUTCOME_UNKNOWN and blocks a duplicate until reconciliation.
     */
    private fun performIdempotentWrite(
        idempotencyKey: String,
        fingerprint: String,
        action: (String) -> String
    ): String {
        val token = credentials.accessToken()
            ?.takeIf { it.isNotBlank() && it.length <= 512 && !it.contains('\\n') && !it.contains('\\r') }
            ?: throw IllegalStateException("github_credentials_unavailable")
        when (val decision = writeAttemptLedger.begin(idempotencyKey, fingerprint)) {
            is OrionGitHubWriteAttemptDecision -> when (decision.state) {
                OrionGitHubWriteAttemptState.STARTED -> Unit
                OrionGitHubWriteAttemptState.ALREADY_COMPLETED ->
                    return decision.reference ?: throw IllegalStateException("github_completed_reference_missing")
                OrionGitHubWriteAttemptState.OUTCOME_UNKNOWN ->
                    throw IllegalStateException("github_write_outcome_unknown_manual_reconciliation_required")
                OrionGitHubWriteAttemptState.KEY_CONFLICT ->
                    throw IllegalStateException("github_write_idempotency_key_conflict")
                OrionGitHubWriteAttemptState.STORAGE_UNAVAILABLE ->
                    throw IllegalStateException("github_write_ledger_unavailable")
                OrionGitHubWriteAttemptState.CAPACITY_REACHED ->
                    throw IllegalStateException("github_write_ledger_capacity_reached")
            }
        }
        val reference = action(token)
        if (!writeAttemptLedger.complete(idempotencyKey, fingerprint, reference)) {
            throw IllegalStateException("github_write_result_not_persisted_manual_reconciliation_required")
        }
        return reference
    }

    private fun request(method: String, path: String, payload: JSONObject? = null, accessToken: String? = null): JSONObject {
        require(path.startsWith("/") && !path.startsWith("//")) { "invalid_api_path" }
        val token = credentials.accessToken()
            ?.takeIf { it.isNotBlank() && it.length <= 512 && !it.contains('\n') && !it.contains('\r') }
            ?: throw IllegalStateException("github_credentials_unavailable")

        val connection = (URL("https://api.github.com/repos/$owner/$repository$path")
            .openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = method
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("User-Agent", "ORION-Android-GitHub-Gateway")
            if (payload != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
                require(bytes.size <= 384 * 1024) { "github_request_too_large" }
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                // Do not surface GitHub's response body or headers to model-facing code.
                throw IllegalStateException("github_http_$status")
            }
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > maxResponseBytes) {
                        throw IllegalStateException("github_response_too_large")
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            return JSONObject(String(bytes, StandardCharsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }

    private fun requireSafeBranch(branch: String, allowPinnedIntegrationBase: Boolean = false) {
        if (allowPinnedIntegrationBase && branch == PINNED_INTEGRATION_BASE) return
        require(branch.length in 3..120)
        require(!branch.equals("main", true) && !branch.equals("master", true))
        require(!branch.startsWith("release/", true) && !branch.startsWith("production/", true))
        require(branch.matches(Regex("(feature|agent)/[A-Za-z0-9][A-Za-z0-9._/-]{1,110}")))
        require(!branch.contains("..") && !branch.contains("@{") && !branch.endsWith("/") &&
            !branch.endsWith(".") && !branch.contains("//") && !branch.contains(92.toChar()))
        require(branch.split("/").none { it.isEmpty() || it.startsWith(".") || it.endsWith(".lock") })
    }

    private companion object {
        const val PINNED_INTEGRATION_BASE = "integration/orion-nine-workstreams-final-20261214"
    }
    private fun requireSafePath(path: String) {
        require(path.length in 1..240 && !path.startsWith("/") && !path.contains("\\"))
        require(path.split("/").none { it.isEmpty() || it == "." || it == ".." })
        val lower = path.lowercase()
        require(!path.split("/").any { it.startsWith(".") })
        require(!lower.startsWith("gradle/") && !lower.startsWith(".github/"))
        require(listOf("secret", "credential", "keystore").none { lower.contains(it) })
        require(!listOf(".jks", ".keystore", ".pem", ".key", ".properties", ".yml", ".yaml", ".toml", ".lock")
            .any { lower.endsWith(it) })
        require(listOf(".kt", ".java", ".md", ".txt").any { lower.endsWith(it) })
    }

    private fun sha256(value: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun encodePath(path: String): String =
        path.split("/").joinToString("/") { encode(it) }
}
