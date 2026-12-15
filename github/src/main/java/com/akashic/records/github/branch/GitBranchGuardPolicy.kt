package com.akashic.records.github.branch

import com.akashic.records.core.model.GitState

/**
 * 기본 브랜치 보호, Force Push 차단, 커밋/푸시 전 Diff 검토 검증 정책 (명세서 11.2, 11.6항).
 */
class GitBranchGuardPolicy {

    sealed interface GuardDecision {
        data object Allowed : GuardDecision
        data class Blocked(val reason: String) : GuardDecision
    }

    /**
     * 원격 Push 실행 전 브랜치 보호 정책 및 사용자 Diff 검토 여부를 검증합니다.
     */
    fun validatePush(
        gitState: GitState,
        targetBranch: String,
        commitMessage: String,
        changedFilePaths: List<String>,
        isDiffReviewedByUser: Boolean,
        forcePush: Boolean = false
    ): GuardDecision {
        if (forcePush) {
            return GuardDecision.Blocked("강제 푸시(Force Push)는 원격 이력 손실 위험으로 금지됩니다.")
        }
        if (targetBranch.isBlank()) {
            return GuardDecision.Blocked("대상 브랜치 이름이 비어 있습니다.")
        }
        if (gitState.hasMergeConflicts) {
            return GuardDecision.Blocked("해결되지 않은 병합 충돌이 있어 Push할 수 없습니다.")
        }
        if (commitMessage.isBlank()) {
            return GuardDecision.Blocked("커밋 메시지를 입력해야 합니다.")
        }
        if (changedFilePaths.isEmpty()) {
            return GuardDecision.Blocked("변경된 파일이 없어 커밋 및 Push를 수행할 수 없습니다.")
        }
        if (!isDiffReviewedByUser) {
            return GuardDecision.Blocked("Push 전 변경 파일 및 Diff 사용자 검토가 완료되지 않았습니다.")
        }
        val isProtectedTarget = gitState.isDefaultBranchProtected &&
            (targetBranch == gitState.defaultBranch || targetBranch == "main" || targetBranch == "master")
        if (isProtectedTarget) {
            return GuardDecision.Blocked(
                "기본 브랜치('$targetBranch')는 보호되어 직접 Push가 차단되었습니다. 작업 브랜치를 생성해 Push해 주세요."
            )
        }
        return GuardDecision.Allowed
    }

    /**
     * 안전한 기능/작업 브랜치 이름을 생성합니다.
     */
    fun suggestFeatureBranchName(rawTopic: String): String {
        val slug = rawTopic.trim().lowercase()
            .replace(Regex("[^a-z0-9._-]+"), "-")
            .trim('-')
            .ifBlank { "work" }
        return "feature/$slug"
    }
}
