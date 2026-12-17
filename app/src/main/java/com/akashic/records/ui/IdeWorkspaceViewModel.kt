    fun pushCurrentOrProjectToGitHub(
        owner: String,
        repo: String,
        branch: String,
        commitMessage: String,
        pushAllProjectFiles: Boolean
    ) {
        val project = _uiState.value.activeProject ?: return
        val rootPath = (project.storageLocation as? StorageLocation.InternalStorage)?.rootAbsolutePath ?: return

        viewModelScope.launch {
            saveCurrentFileNow()
            _uiState.update { it.copy(isBusy = true, operationStatusLog = "GitHub Push 준비 중…") }
            try {
                val token: String = container.gitHubAuthManager.getPersonalAccessToken().getOrThrow()

                val rootDir = File(rootPath)
                val changes: List<GitPushFileChange> = if (pushAllProjectFiles) {
                    _uiState.value.fileEntries
                        .filter { !it.isDirectory && isTextEditable(it.relativePath) }
                        .map { entry ->
                            GitPushFileChange(
                                relativePath = entry.relativePath,
                                content = File(rootDir, entry.relativePath).readText()
                            )
                        }
                } else {
                    val activePath = _uiState.value.activeFilePath ?: error("열린 파일이 없습니다.")
                    listOf(
                        GitPushFileChange(
                            relativePath = activePath,
                            content = _uiState.value.activeFileContent
                        )
                    )
                }

                val pushResult = container.gitSyncOrchestrator.pushFilesWithConfirmation(
                    projectId = project.id,
                    owner = owner.trim(),
                    repo = repo.trim(),
                    branch = branch.trim().ifBlank { "main" },
                    commitMessage = commitMessage.ifBlank { "Update from Akashic Re Cords" },
                    changes = changes,
                    accessToken = token,
                    userApproved = true
                ).getOrThrow()

                val sha: String = pushResult.toString().take(7).ifBlank { "OK" }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        operationStatusLog = "GitHub Push 완료 ($sha)"
                    )
                }
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        operationStatusLog = "GitHub Push 실패: ${err.message}"
                    )
                }
            }
        }
    }

    fun triggerRemoteAndroidBuild(
        owner: String,
        repo: String,
        branch: String,
        artifactType: ArtifactType
    ) {
        val project = _uiState.value.activeProject ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, operationStatusLog = "GitHub Actions 원격 빌드 요청 중…") }
            try {
                val token: String = container.gitHubAuthManager.getPersonalAccessToken().getOrThrow()

                val runInfo = container.actionsBuildClient.dispatchWorkflow(
                    request = WorkflowDispatchRequest(
                        owner = owner.trim(),
                        repo = repo.trim(),
                        workflowFileName = "android-build.yml",
                        branch = branch.trim().ifBlank { "main" },
                        requestedArtifactType = artifactType
                    ),
                    accessToken = token
                ).getOrThrow()

                val record = BuildRecord(
                    id = "build_${System.currentTimeMillis()}",
                    projectId = project.id,
                    workflowName = "android-build.yml",
                    branch = branch.trim().ifBlank { "main" },
                    commitSha = runInfo.headSha,
                    remoteRunId = runInfo.runId,
                    status = BuildStatus.QUEUED,
                    currentStep = runInfo.currentStep ?: "QUEUED",
                    startedAtEpochMillis = System.currentTimeMillis()
                )
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        latestBuildRecord = record,
                        operationStatusLog = "원격 빌드 대기열 등록 완료 (Run #${record.remoteRunId ?: "-"})"
                    )
                }
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        operationStatusLog = "원격 빌드 요청 실패: ${err.message}"
                    )
                }
            }
        }
    }
