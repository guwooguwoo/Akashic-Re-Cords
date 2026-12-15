
package com.akashic.records.github.auth

import com.akashic.records.core.contract.AuditLogger
import com.akashic.records.core.model.AuditRecord
import com.akashic.records.data.security.KeystoreSecretStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

class GitHubAuthManager(
    private val credentialStorage: KeystoreSecretStorage,
    private val auditLogger: AuditLogger
) {
    suspend fun hasActiveToken(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            !credentialStorage.readSecret(TOKEN_SLOT)
                .getOrThrow()
                .isNullOrBlank()
        }.getOrDefault(false)
    }

    suspend fun savePersonalAccessToken(token: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(token.isNotBlank()) {
                    "GitHub 인증 토큰을 입력해야 합니다."
                }

                credentialStorage.saveSecret(TOKEN_SLOT, token).getOrThrow()

                auditLogger.append(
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
        }

    suspend fun getPersonalAccessToken(): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                credentialStorage.readSecret(TOKEN_SLOT)
                    .getOrThrow()
                    ?.takeIf { it.isNotBlank() }
                    ?: error("GitHub 인증 토큰이 등록되지 않았습니다.")
            }
        }

    suspend fun deletePersonalAccessToken(): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                check(credentialStorage.deleteSecret(TOKEN_SLOT)) {
                    "GitHub 인증 토큰을 삭제하지 못했습니다."
                }

                auditLogger.append(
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
        }

    companion object {
        private const val TOKEN_SLOT = "github_personal_access_token"
    }
}
