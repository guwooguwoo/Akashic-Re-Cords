package com.akashic.records.core.model

/**
 * 지원하는 3가지 공식 프로젝트 유형 (최종 설계 명세서 1.3항).
 */
enum class ProjectType {
    WEB,
    ANDROID_NATIVE,
    GENERAL_SOURCE
}

/**
 * 통합 작업 관리 상태 (최종 설계 명세서 14장).
 */
enum class TaskStatus {
    RUNNING,
    PENDING,
    COMPLETED,
    FAILED,
    CANCELLED,
    AWAITING_APPROVAL
}

/**
 * 변경 제안 승인 상태 (최종 설계 명세서 9.4항).
 */
enum class ApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    INVALIDATED
}

/**
 * 진단 심각도 및 분석 출처 구분 (최종 설계 명세서 10장).
 */
enum class DiagnosticSeverity {
    ERROR,
    WARNING,
    INFO
}

enum class DiagnosticSource {
    STATIC_ANALYSIS,
    BUILD_RUNTIME,
    AI_INFERENCE
}

/**
 * 원격 빌드 진행 상태 (최종 설계 명세서 12.4항).
 */
enum class BuildStatus {
    QUEUED,
    RUNNING,
    SUCCESS,
    FAILED,
    CANCELLED
}

enum class ArtifactType {
    DEBUG_APK,
    RELEASE_APK,
    RELEASE_AAB
}

enum class SnapshotTrigger {
    AUTO_SAVE,
    BEFORE_DELETE,
    BEFORE_AI_APPLY,
    BEFORE_GIT_PULL,
    BEFORE_RESTORE,
    MANUAL
}

enum class BackupPackageType {
    STANDARD,
    FULL,
    CUSTOM
}

enum class EditorSplitOrientation {
    NONE,
    HORIZONTAL,
    VERTICAL
}

/**
 * 프로젝트 루트 저장 위치 구분 (최종 설계 명세서 4.3항).
 * 일반 파일 시스템 경로와 SAF content:// URI의 혼용을 타입 수준에서 차단합니다.
 */
sealed interface StorageLocation {
    data class InternalStorage(val rootAbsolutePath: String) : StorageLocation {
        init {
            require(rootAbsolutePath.isNotBlank()) { "내부 저장소 경로는 비어 있을 수 없습니다." }
            require(!rootAbsolutePath.startsWith("content://")) {
                "InternalStorage에는 SAF content:// URI를 사용할 수 없습니다."
            }
        }
    }

    data class SafStorage(val treeUriString: String) : StorageLocation {
        init {
            require(treeUriString.startsWith("content://")) {
                "SafStorage는 반드시 content:// URI 형식이어야 합니다."
            }
        }
    }
}

/**
 * 개별 파일 위치 참조 모델.
 * 프로젝트 루트 기준 정규화된 상대 경로(relativePath)를 공통으로 유지합니다.
 */
sealed interface FileLocation {
    val relativePath: String

    data class InternalFile(
        val projectRootPath: String,
        override val relativePath: String
    ) : FileLocation {
        init {
            require(!projectRootPath.startsWith("content://")) {
                "InternalFile에는 SAF content:// URI를 사용할 수 없습니다."
            }
            require(!relativePath.startsWith("/") && !relativePath.contains("..")) {
                "유효하지 않은 상대 경로입니다: $relativePath"
            }
        }
    }

    data class SafFile(
        val treeUriString: String,
        val documentUriString: String,
        override val relativePath: String
    ) : FileLocation {
        init {
            require(treeUriString.startsWith("content://")) {
                "SafFile treeUriString은 반드시 content:// URI여야 합니다."
            }
            require(documentUriString.startsWith("content://")) {
                "SafFile documentUriString은 반드시 content:// URI여야 합니다."
            }
            require(!relativePath.startsWith("/") && !relativePath.contains("..")) {
                "유효하지 않은 상대 경로입니다: $relativePath"
            }
        }
    }
}
