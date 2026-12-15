package com.akashic.records.ui

import androidx.lifecycle.ViewModel
// ... existing code ...
        viewModelScope.launch {
            val loc = FileLocation.InternalFile(root.rootAbsolutePath, relativePath)
            container.fileLockManager.withFileLock<Unit>(project.id, relativePath, "ManualSave") {
                // 명세서 13.1항: 저장 전 스냅샷 생성 및 무결성 검증
                if (container.fileStorage.exists(loc)) {
                    val snapRes = container.snapshotManager.createAndVerifySnapshot(
                        project = project,
                        location = loc,
                        trigger = SnapshotTrigger.AUTO_SAVE
                    )
                    if (snapRes.isFailure) {
                        appendLog("ERROR", "스냅샷 생성 실패로 저장이 중단되었습니다: ${snapRes.exceptionOrNull()?.message}")
                        return@withFileLock
                    }
                    val createdSnapshot: Snapshot? = snapRes.getOrNull()
                    if (createdSnapshot != null) {
                        _uiState.update { it.copy(snapshots = listOf(createdSnapshot) + it.snapshots.take(29)) }
                    }
                }

                container.fileStorage.writeTextSafely(loc, content).onSuccess {
                    val nextVer = (_uiState.value.fileVersions[relativePath] ?: 1L) + 1L
                    var session = _uiState.value.editorSession
                    if (session != null) {
                        for (g in session.groups) {
                            for (t in g.tabs) {
                                if (t.fileRelativePath == relativePath) {
                                    session = container.editorSessionController.markTabSaved(
                                        session = session,
                                        groupId = g.id,
                                        tabId = t.id,
                                        newFileVersion = nextVer
                                    )
                                }
                            }
                        }
                    }
                    _uiState.update {
                        it.copy(
                            editorSession = session,
                            fileVersions = it.fileVersions + (relativePath to nextVer),
                            previewRefreshNonce = it.previewRefreshNonce + 1,
                            statusBannerMessage = "저장 완료: $relativePath (v$nextVer)"
                        )
                    }
                    appendLog("INFO", "파일 안전 저장 완료: $relativePath (v$nextVer)")
                    refreshFileTree()
                }.onFailure { err ->
                    appendLog("ERROR", "파일 저장 실패($relativePath): ${err.message}")
                }
                Unit
            }
        }
    }
// ... existing code ...
