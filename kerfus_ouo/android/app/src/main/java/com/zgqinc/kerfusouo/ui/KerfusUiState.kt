package com.zgqinc.kerfusouo.ui

import androidx.annotation.StringRes
import com.zgqinc.kerfusouo.R
import com.zgqinc.kerfusouo.data.KerfusPoseBundle
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig

enum class Expression(val id: String, @param:StringRes val labelRes: Int) {
    IDLE("idle", R.string.expr_idle),
    HAPPY_1("happy_1", R.string.expr_happy_1),
    HAPPY_2("happy_2", R.string.expr_happy_2),
    HAPPY_3("happy_3", R.string.expr_happy_3),
    HAPPY_4("happy_4", R.string.expr_happy_4),
    ANGRY_1("angry_1", R.string.expr_angry_1),
    ANGRY_2("angry_2", R.string.expr_angry_2),
    SLEEP("sleep", R.string.expr_sleep),
    DIZZY("dizzy", R.string.expr_dizzy);

    companion object {
        fun fromId(id: String?): Expression = entries.firstOrNull { it.id == id } ?: IDLE
    }
}

data class UserSettings(
    val lockEmotions: Boolean = false,
    val staticMood: Boolean = false,
    val disableMouthStretch: Boolean = false,
    val disableTiltWink: Boolean = false,
    val disableShake: Boolean = false,
    val allowSleep: Boolean = true,
    val hideCornerBtn: Boolean = false,
    val showToast: Boolean = false,
    val mood: Int = 0,
    val themeId: String = KerfusThemeConfig.CLASSIC_ID,
    val lastFixedThemeId: String = KerfusThemeConfig.CLASSIC_ID,
    val useDynamicIcon: Boolean = false,
    val oledDynamicBg: Boolean = false,
)

data class KerfusUiState(
    val settings: UserSettings = UserSettings(),
    val currentExpr: Expression = Expression.IDLE,
    val poses: KerfusPoseBundle? = null,
    val isPaused: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val isApplyingIcon: Boolean = false,
)

sealed interface KerfusEvent {
    data class ToastRes(
        @param:StringRes val resId: Int,
        val arg: String? = null,
        val longDuration: Boolean = false,
    ) : KerfusEvent

    data class Haptic(val durationMs: Int) : KerfusEvent
    data class SyncIcon(val useDynamic: Boolean, val applyWithClose: Boolean = false) : KerfusEvent
}
