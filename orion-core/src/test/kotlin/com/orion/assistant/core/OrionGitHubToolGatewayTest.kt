package com.orion.assistant.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrionGitHubToolGatewayTest {
    private class Backend : OrionGitHubBackend {
        var calls = 0
        override fun readFile(branch: String, path: String): String { calls++; return "file:$path" }
        override fun readCi(branch: String): String { calls++; return "ci:green" }
        override fun replaceFileAndCommit(branch: String, path: String, patch: String, idempotencyKey: String): String {
            calls++; return "patch:$idempotencyKey"
        }
        override fun createBranch(branch: String, baseBranch: String): String { calls++; return branch }
        override fun openPullRequest(headBranch: String, baseBranch: String, title: String, body: String): String {
            calls++; return "pr:$headBranch"
        }
    }

    private class Audit : OrionGitHubAuditSink {
        val entries = mutableListOf<OrionGitHubAuditEntry>()
        var accepts = true
        override fun append(entry: OrionGitHubAuditEntry): Boolean {
            if (!accepts) return false
            entries += entry
            return true
        }
    }

    private fun request(
        operation: OrionGitHubOperation = OrionGitHubOperation.READ_FILE,
        agentId: String = "core.architecture",
        branch: String = "feature/orion-agent-work",
        path: String? = "orion-core/src/main/kotlin/Example.kt",
        patch: String? = null,
        approvalId: String? = null
    ) = OrionGitHubRequest(
        runId = "run-20261215-0001",
        agentId = agentId,
        operation = operation,
        branch = branch,
        path = path,
        patch = patch,
        title = "ORION change",
        body = "Reviewed proposal",
        approvalId = approvalId
    )

    private fun approvedVerifier() = OrionGitHubApprovalVerifier { id, _ -> id.startsWith("approval-") }

    @Test fun permitsReadOfAllowedSourceAndRecordsIt() {
        val backend = Backend()
        val audit = Audit()
        val gateway = OrionGitHubToolGateway(backend, OrionGitHubAuthorizationPolicy(), audit)
        val result = gateway.execute(request())
        assertTrue(result.success)
        assertEquals("file:orion-core/src/main/kotlin/Example.kt", result.content)
        assertEquals(1, backend.calls)
        assertEquals("read_ok", audit.entries.last().resultCode)
    }

    @Test fun blocksMainAndProtectedFilesBeforeBackend() {
        val backend = Backend()
        val audit = Audit()
        val gateway = OrionGitHubToolGateway(backend, OrionGitHubAuthorizationPolicy(), audit)
        assertEquals("branch_not_allowed", gateway.execute(request(branch = "main")).resultCode)
        assertEquals("path_not_allowed", gateway.execute(request(path = ".github/workflows/ci.yml")).resultCode)
        assertEquals("path_not_allowed", gateway.execute(request(path = "gradle/libs.versions.toml")).resultCode)
        assertEquals(0, backend.calls)
    }

    @Test fun rejectsAmbiguousGitBranchNames() {
        val policy = OrionGitHubAuthorizationPolicy()
        assertFalse(policy.isSafeBranch("feature/a//b"))
        assertFalse(policy.isSafeBranch("feature/a/../b"))
        assertFalse(policy.isSafeBranch("feature/.hidden"))
        assertFalse(policy.isSafeBranch("feature/a.lock"))
        assertFalse(policy.isSafeBranch("feature/a/"))
        assertTrue(policy.isSafeBranch("feature/orion-agent-work"))
        assertTrue(policy.isSafeBranch("agent/connect-github-work"))
    }

    @Test fun rejectsTraversalAndUnsafePathForms() {
        val policy = OrionGitHubAuthorizationPolicy()
        assertFalse(policy.isAllowedPath("../secrets.txt"))
        assertFalse(policy.isAllowedPath("src/../../secret.kt"))
        assertFalse(policy.isAllowedPath("/absolute/File.kt"))
        assertFalse(policy.isAllowedPath("src\\File.kt"))
        assertTrue(policy.isAllowedPath("orion-core/src/test/kotlin/SafeTest.kt"))
    }

    @Test fun requiresApprovalForEveryWriteOperation() {
        val backend = Backend()
        val gateway = OrionGitHubToolGateway(backend, OrionGitHubAuthorizationPolicy(), Audit())
        assertEquals("approval_required", gateway.execute(
            request(OrionGitHubOperation.REPLACE_FILE_AND_COMMIT, patch = "*** Begin Patch")
        ).resultCode)
        assertEquals("approval_required", gateway.execute(
            request(OrionGitHubOperation.CREATE_BRANCH, path = null)
        ).resultCode)
        assertEquals("approval_required", gateway.execute(
            request(OrionGitHubOperation.OPEN_PULL_REQUEST, path = null)
        ).resultCode)
        assertEquals(0, backend.calls)
    }

    @Test fun rejectsForgedApprovalEvenWhenAgentProvidesAnApprovalId() {
        val backend = Backend()
        val gateway = OrionGitHubToolGateway(
            backend, OrionGitHubAuthorizationPolicy(), Audit(),
            OrionGitHubApprovalVerifier { _, _ -> false }
        )
        val result = gateway.execute(request(
            OrionGitHubOperation.REPLACE_FILE_AND_COMMIT, patch = "*** Begin Patch", approvalId = "approval-forged"
        ))
        assertEquals("approval_invalid", result.resultCode)
        assertEquals(0, backend.calls)
    }

    @Test fun qaCannotModifyRepositoryEvenWithApproval() {
        val gateway = OrionGitHubToolGateway(
            Backend(), OrionGitHubAuthorizationPolicy(), Audit(), approvedVerifier()
        )
        val result = gateway.execute(request(
            OrionGitHubOperation.REPLACE_FILE_AND_COMMIT, agentId = "qa.security",
            patch = "*** Begin Patch", approvalId = "approval-1"
        ))
        assertEquals("qa_write_forbidden", result.resultCode)
    }

    @Test fun approvedPatchIsAuditedAndUsesRunIdAsIdempotencyKey() {
        val backend = Backend()
        val audit = Audit()
        val gateway = OrionGitHubToolGateway(
            backend, OrionGitHubAuthorizationPolicy(), audit, approvedVerifier()
        )
        val result = gateway.execute(request(
            OrionGitHubOperation.REPLACE_FILE_AND_COMMIT, patch = "*** Begin Patch",
            approvalId = "approval-20261215"
        ))
        assertTrue(result.success)
        assertEquals("patch:run-20261215-0001:orion-core/src/main/kotlin/Example.kt", result.reference)
        assertEquals(2, audit.entries.size)
        assertTrue(audit.entries.all { it.approvalId == "approval-20261215" })
    }

    @Test fun failsClosedWhenAuditStorageIsUnavailable() {
        val backend = Backend()
        val audit = Audit().apply { accepts = false }
        val gateway = OrionGitHubToolGateway(backend, OrionGitHubAuthorizationPolicy(), audit)
        assertEquals("audit_unavailable", gateway.execute(request()).resultCode)
        assertEquals(0, backend.calls)
    }

    @Test fun rejectsOversizedPatchAndInvalidRunId() {
        val policy = OrionGitHubAuthorizationPolicy(maxPatchCharacters = 10)
        val large = request(OrionGitHubOperation.REPLACE_FILE_AND_COMMIT, patch = "x".repeat(11),
            approvalId = "approval-1")
        assertEquals("patch_size_invalid", policy.validate(large))
        assertEquals("invalid_run_id", policy.validate(large.copy(runId = "short")))
    }

    @Test fun auditDoesNotContainPatchContents() {
        val audit = Audit()
        val gateway = OrionGitHubToolGateway(
            Backend(), OrionGitHubAuthorizationPolicy(), audit, approvedVerifier()
        )
        val secretLikePatch = "token=never-log-this"
        gateway.execute(request(OrionGitHubOperation.REPLACE_FILE_AND_COMMIT, patch = secretLikePatch,
            approvalId = "approval-2"))
        assertFalse(audit.entries.toString().contains(secretLikePatch))
    }
}
