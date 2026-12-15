package com.akashic.records.ai.privacy

import com.akashic.records.ai.provider.AiPromptContextFile

data class FilteredContextResult(
    val sanitizedFiles: List<AiPromptContextFile>,
    val excludedSensitiveFiles: List<String>,
    val maskedSecretCount: Int,
    val truncatedFiles: List<String>
) {
    val hasSensitiveWarning: Boolean
        get() = excludedSensitiveFiles.isNotEmpty() || maskedSecretCount > 0
}

/**
 * AI 전송 범위 제한 및 민감정보 탐지·마스킹 필터 (명세서 9.3, 17장).
 * 프로젝트 전체 자동 전송을 방지하고, 비밀키·토큰·민감 파일이 외부 AI로 유출되지 않도록 보호합니다.
 */
class AiContextPrivacyFilter(
    private val maxIncludedFiles: Int = 8,
    private val maxCharsPerFile: Int = 32_000
) {

    fun prepareSafeContext(
        selectedFiles: List<AiPromptContextFile>,
        allowSensitiveFilesExplicitly: Boolean = false
    ): FilteredContextResult {
        require(selectedFiles.size <= maxIncludedFiles) {
            "한 번의 AI 요청에는 최대 ${maxIncludedFiles}개 파일까지만 포함할 수 있습니다 (현재: ${selectedFiles.size}개)."
        }

        val sanitized = mutableListOf<AiPromptContextFile>()
        val excludedSensitive = mutableListOf<String>()
        val truncated = mutableListOf<String>()
        var totalMaskedCount = 0

        for (file in selectedFiles) {
            if (!allowSensitiveFilesExplicitly && isSensitiveFilePath(file.relativePath)) {
                excludedSensitive.add(file.relativePath)
                continue
            }

            var content = file.content
            if (content.length > maxCharsPerFile) {
                content = content.take(maxCharsPerFile) + "\n// ... [TRUNCATED FOR CONTEXT LIMIT] ..."
                truncated.add(file.relativePath)
            }

            val (maskedContent, count) = maskInlineSecrets(content)
            totalMaskedCount += count

            sanitized.add(file.copy(content = maskedContent))
        }

        return FilteredContextResult(
            sanitizedFiles = sanitized,
            excludedSensitiveFiles = excludedSensitive,
            maskedSecretCount = totalMaskedCount,
            truncatedFiles = truncated
        )
    }

    fun maskInlineSecrets(text: String): Pair<String, Int> {
        var result = text
        var count = 0

        for (pattern in SECRET_PATTERNS) {
            result = pattern.replace(result) { match ->
                count++
                val prefix = match.value.take(4)
                "$prefix***[REDACTED_SECRET]***"
            }
        }
        return result to count
    }

    companion object {
        private val SECRET_PATTERNS = listOf(
            Regex("""AIza[0-9A-Za-z\-_]{20,}"""),
            Regex("""sk-[A-Za-z0-9\-_]{20,}"""),
            Regex("""ghp_[A-Za-z0-9]{20,}"""),
            Regex("""github_pat_[A-Za-z0-9_]{20,}"""),
            Regex("""Bearer\s+[A-Za-z0-9\-._~+/]+=*""")
        )

        fun isSensitiveFilePath(relativePath: String): Boolean {
            val name = relativePath.substringAfterLast('/')
            return name == ".env" ||
                name.startsWith(".env.") ||
                name == "local.properties" ||
                name.endsWith(".keystore") ||
                name.endsWith(".jks") ||
                name.endsWith(".p12") ||
                name.endsWith(".pem")
        }
    }
}
