package com.akashic.records.ai.provider

/**
 * 지원 AI 제공자 구분 (명세서 9.1항). 향후 추가 제공자 확장을 위해 providerId 문자열과 병행 관리합니다.
 */
enum class BuiltInAiProvider(val providerId: String, val displayName: String, val keystoreSlotKey: String) {
    GEMINI("gemini", "Google Gemini", "ai_api_key_gemini"),
    OPENAI("openai", "OpenAI", "ai_api_key_openai"),
    CLAUDE("claude", "Anthropic Claude", "ai_api_key_claude")
}

enum class AiTaskComplexity {
    LIGHTWEIGHT_QA,      // 간단한 코드 설명, 문서 요약 -> 경량 모델 권장
    STANDARD_EDIT,       // 일반 코드 작성, 오류 분석
    COMPLEX_REFACTOR     // 다중 파일 패치, 복합 구조 분석 -> 고성능 모델 권장
}

data class AiModelDescriptor(
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val isLightweight: Boolean,
    val inputCostPer1kTokensUsd: Double,
    val outputCostPer1kTokensUsd: Double
)

data class AiPromptContextFile(
    val relativePath: String,
    val content: String,
    val fileVersion: Long
)

data class AiCompletionRequest(
    val requestId: String,
    val projectId: String,
    val conversationId: String,
    val providerId: String,
    val modelId: String,
    val systemInstruction: String,
    val userPrompt: String,
    val contextFiles: List<AiPromptContextFile>
)

data class AiCompletionResponse(
    val rawText: String,
    val promptTokens: Int,
    val completionTokens: Int,
    val finishReason: String // "STOP", "MAX_TOKENS", "ERROR", etc.
)

/**
 * Gemini, OpenAI, Claude 및 향후 추가 제공자용 공통 어댑터 인터페이스 (명세서 9.1항).
 */
interface AiProviderAdapter {
    val providerId: String
    val displayName: String
    fun supportedModels(): List<AiModelDescriptor>
    suspend fun generateCompletion(request: AiCompletionRequest, apiKey: String): Result<AiCompletionResponse>
}

/**
 * AI 제공자 등록소 및 작업 유형별 권장 모델 선택기.
 */
class AiProviderRegistry {
    private val adapters = LinkedHashMap<String, AiProviderAdapter>()

    fun register(adapter: AiProviderAdapter) {
        adapters[adapter.providerId] = adapter
    }

    fun getAdapter(providerId: String): AiProviderAdapter? = adapters[providerId]

    fun listProviders(): List<AiProviderAdapter> = adapters.values.toList()

    fun recommendModel(providerId: String, complexity: AiTaskComplexity): AiModelDescriptor? {
        val models = adapters[providerId]?.supportedModels() ?: return null
        return when (complexity) {
            AiTaskComplexity.LIGHTWEIGHT_QA -> models.firstOrNull { it.isLightweight } ?: models.firstOrNull()
            AiTaskComplexity.STANDARD_EDIT,
            AiTaskComplexity.COMPLEX_REFACTOR -> models.firstOrNull { !it.isLightweight } ?: models.firstOrNull()
        }
    }
}

/**
 * 요청 전 토큰 및 예상 비용 계산, 사용자 예산 한도 초과 사전 차단기 (명세서 9.5항).
 */
class AiUsageAndBudgetGuard {

    data class CostEstimate(
        val estimatedPromptTokens: Int,
        val estimatedCompletionTokens: Int,
        val estimatedCostUsd: Double,
        val exceedsBudget: Boolean
    )

    fun estimateRequestCost(
        request: AiCompletionRequest,
        model: AiModelDescriptor,
        remainingBudgetUsd: Double?,
        expectedMaxOutputTokens: Int = 1024
    ): CostEstimate {
        val totalChars = request.systemInstruction.length +
            request.userPrompt.length +
            request.contextFiles.sumOf { it.relativePath.length + it.content.length }

        // 보수적 토큰 추정 (약 3.5자당 1토큰)
        val promptTokens = ((totalChars / 3.5).toInt()).coerceAtLeast(1)
        val estimatedUsd = (promptTokens / 1000.0) * model.inputCostPer1kTokensUsd +
            (expectedMaxOutputTokens / 1000.0) * model.outputCostPer1kTokensUsd

        val exceeds = remainingBudgetUsd != null && estimatedUsd > remainingBudgetUsd
        return CostEstimate(
            estimatedPromptTokens = promptTokens,
            estimatedCompletionTokens = expectedMaxOutputTokens,
            estimatedCostUsd = estimatedUsd,
            exceedsBudget = exceeds
        )
    }
}
