
package com.akashic.records.github.auth

import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.data.security.KeystoreSecretStorage
import java.util.UUID

/**
 * GitHub Personal Access Token 인증정보 관리.
 *
 * 실제 암호화 저장은 data 모듈의 KeystoreSecretStorage에 위임한다.
 * 토큰 원문은 감사 로그에 기록하지 않는다.
 */
class GitHubAuthManager(
    private val secretStorage: KeystoreSecretStorage,
    private val auditLogger: AuditLogger? = null
) {
    suspend fun savePersonalAccessToken(token: String): Result<Unit> = runCatching {
        val normalizedToken = token.trim()
        require(normalizedToken.isNotBlank()) {
            "GitHub 인증 토큰을 입력해야 합니다."
        }

        secretStorage.saveSecret(TOKEN_SLOT, normalizedToken).getOrThrow()

        auditLogger?.append(
            AuditRecord(
                id = UUID.randomUUID().toString(),
                projectId = null,
                actor = "USER",
                action = "GITHUB_TOKEN_SAVED",
                targetSummary = "GitHub 인증 토큰 저장",
                outcome = "SUCCESS",
                timestampEpochMillis = System.currentTimeMillis()
            )
        )
    }

    fun getPersonalAccessToken(): Result<String?> =
        secretStorage.readSecret(TOKEN_SLOT)

    fun hasActiveToken(): Boolean =
        getPersonalAccessToken().getOrNull()?.isNotBlank() == true

    suspend fun deletePersonalAccessToken(): Result<Unit> = runCatching {
        check(secretStorage.deleteSecret(TOKEN_SLOT)) {
            "GitHub 인증 토큰 삭제에 실패했습니다."
        }

        auditLogger?.append(
            AuditRecord(
                id = UUID.randomUUID().toString(),
                projectId = null,
                actor = "USER",
                action = "GITHUB_TOKEN_DELETED",
                targetSummary = "GitHub 인증 토큰 삭제",
                outcome = "SUCCESS",
                timestampEpochMillis = System.currentTimeMillis()
            )
        )
    }

    companion object {
        private const val TOKEN_SLOT = "github_personal_access_token"
    }
}
