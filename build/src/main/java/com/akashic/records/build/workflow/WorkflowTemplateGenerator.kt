package com.akashic.records.build.workflow

import com.akashic.records.core.model.ArtifactType

/**
 * GitHub Actions 안전 빌드 워크플로 YAML 템플릿 생성기 (명세서 12.2, 12.3, 17장).
 */
class WorkflowTemplateGenerator {

    fun generateAndroidWorkflowYaml(
        artifactType: ArtifactType,
        javaVersion: String = "17",
        gradleVersion: String = "8.9"
    ): String {
        return when (artifactType) {
            ArtifactType.DEBUG_APK -> buildDebugApkYaml(javaVersion, gradleVersion)
            ArtifactType.RELEASE_APK -> buildSignedReleaseYaml(
                taskName = "assembleRelease",
                artifactName = "app-release-apk",
                artifactPath = "app/build/outputs/apk/release/*.apk",
                javaVersion = javaVersion,
                gradleVersion = gradleVersion
            )
            ArtifactType.RELEASE_AAB -> buildSignedReleaseYaml(
                taskName = "bundleRelease",
                artifactName = "app-release-aab",
                artifactPath = "app/build/outputs/bundle/release/*.aab",
                javaVersion = javaVersion,
                gradleVersion = gradleVersion
            )
        }
    }

    private fun buildDebugApkYaml(javaVersion: String, gradleVersion: String): String = """
name: Android Debug APK Build

on:
  workflow_dispatch:

jobs:
  build-debug:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$javaVersion'
      - uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '$gradleVersion'
      - name: Build Debug APK
        run: ./gradlew assembleDebug --stacktrace || gradle assembleDebug --stacktrace
      - name: Upload Debug APK
        uses: actions/upload-artifact@v4
        with:
          name: app-debug-apk
          path: app/build/outputs/apk/debug/*.apk
          if-no-files-found: error
    """.trimIndent()

    private fun buildSignedReleaseYaml(
        taskName: String,
        artifactName: String,
        artifactPath: String,
        javaVersion: String,
        gradleVersion: String
    ): String = """
name: Android Signed Release Build ($taskName)

on:
  workflow_dispatch:

jobs:
  build-release:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$javaVersion'
      - uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '$gradleVersion'
      - name: Decode Temporary Signing Keystore
        env:
          KEYSTORE_B64: ${'$'}{{ secrets.ANDROID_KEYSTORE_BASE64 }}
        run: |
          if [ -z "${'$'}KEYSTORE_B64" ]; then
            echo "Missing ANDROID_KEYSTORE_BASE64 secret" >&2
            exit 1
          fi
          echo "${'$'}KEYSTORE_B64" | base64 --decode > "${'$'}RUNNER_TEMP/release-signing.jks"
      - name: Build Signed Release Artifact
        env:
          SIGNING_STORE_FILE: ${'$'}{{ runner.temp }}/release-signing.jks
          SIGNING_STORE_PASSWORD: ${'$'}{{ secrets.ANDROID_KEYSTORE_PASSWORD }}
          SIGNING_KEY_ALIAS: ${'$'}{{ secrets.ANDROID_KEY_ALIAS }}
          SIGNING_KEY_PASSWORD: ${'$'}{{ secrets.ANDROID_KEY_PASSWORD }}
        run: ./gradlew $taskName --stacktrace || gradle $taskName --stacktrace
      - name: Cleanup Temporary Keystore
        if: always()
        run: rm -f "${'$'}RUNNER_TEMP/release-signing.jks"
      - name: Upload Release Artifact
        uses: actions/upload-artifact@v4
        with:
          name: $artifactName
          path: $artifactPath
          if-no-files-found: error
    """.trimIndent()
}
