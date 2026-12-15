package com.akashic.records.ui.preview

/**
 * 웹 미리보기 및 Android UI 모의 미리보기(명세서 7.5, 7.6, 7.7항)에서 사용하는 뷰포트 프리셋 정의.
 */
enum class PreviewDeviceCategory {
    PHONE,
    FOLDABLE,
    TABLET,
    DESKTOP,
    RESPONSIVE
}

data class PreviewViewportPreset(
    val id: String,
    val label: String,
    val category: PreviewDeviceCategory,
    val widthDp: Int?,
    val heightDp: Int?,
    val densityScale: Float = 1f,
    val isLandscapeDefault: Boolean = false
) {
    val isFluid: Boolean
        get() = widthDp == null || heightDp == null

    companion object {
        val PHONE_COMPACT = PreviewViewportPreset(
            id = "phone_compact",
            label = "Phone (360×800)",
            category = PreviewDeviceCategory.PHONE,
            widthDp = 360,
            heightDp = 800,
            densityScale = 2.75f
        )

        val PHONE_LARGE = PreviewViewportPreset(
            id = "phone_large",
            label = "Phone Large (412×915)",
            category = PreviewDeviceCategory.PHONE,
            widthDp = 412,
            heightDp = 915,
            densityScale = 2.625f
        )

        val FOLDABLE_UNFOLDED = PreviewViewportPreset(
            id = "foldable_unfolded",
            label = "Foldable (673×841)",
            category = PreviewDeviceCategory.FOLDABLE,
            widthDp = 673,
            heightDp = 841,
            densityScale = 2.625f,
            isLandscapeDefault = true
        )

        val TABLET_PORTRAIT = PreviewViewportPreset(
            id = "tablet_portrait",
            label = "Tablet Portrait (800×1280)",
            category = PreviewDeviceCategory.TABLET,
            widthDp = 800,
            heightDp = 1280,
            densityScale = 2.0f
        )

        val TABLET_LANDSCAPE = PreviewViewportPreset(
            id = "tablet_landscape",
            label = "Tablet Landscape (1280×800)",
            category = PreviewDeviceCategory.TABLET,
            widthDp = 1280,
            heightDp = 800,
            densityScale = 2.0f,
            isLandscapeDefault = true
        )

        val FLUID_CONTAINER = PreviewViewportPreset(
            id = "fluid",
            label = "Adaptive / Fill",
            category = PreviewDeviceCategory.RESPONSIVE,
            widthDp = null,
            heightDp = null,
            densityScale = 1.0f
        )

        val DESKTOP_WIDE = PreviewViewportPreset(
            id = "desktop_wide",
            label = "Desktop Wide (1440×900)",
            category = PreviewDeviceCategory.DESKTOP,
            widthDp = 1440,
            heightDp = 900,
            densityScale = 1.0f,
            isLandscapeDefault = true
        )

        val ALL_PRESETS: List<PreviewViewportPreset> = listOf(
            PHONE_COMPACT,
            PHONE_LARGE,
            FOLDABLE_UNFOLDED,
            TABLET_PORTRAIT,
            TABLET_LANDSCAPE,
            DESKTOP_WIDE,
            FLUID_CONTAINER
        )

        fun recommendedForWindowWidth(
            windowWidthDp: Int
         ): PreviewViewportPreset = when {
            windowWidthDp < 600 -> PHONE_LARGE
            windowWidthDp < 840 -> FOLDABLE_UNFOLDED
            windowWidthDp < 1200 -> TABLET_LANDSCAPE
            else -> DESKTOP_WIDE
        }
    }
}
