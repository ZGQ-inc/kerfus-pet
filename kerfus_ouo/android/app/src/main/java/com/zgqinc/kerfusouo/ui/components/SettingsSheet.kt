package com.zgqinc.kerfusouo.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.zgqinc.kerfusouo.R
import com.zgqinc.kerfusouo.data.MqttStatus
import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.KerfusUiState
import com.zgqinc.kerfusouo.ui.UserSettings
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Material 3 settings sheet. Always routes programmatic dismissals through [sheetState.hide]
 * so the sheet animates smoothly down instead of vanishing instantly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: KerfusUiState,
    onDismiss: () -> Unit,
    onSelectExpr: (Expression) -> Unit,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onSaveHaMqttAndReconnect: ((UserSettings) -> UserSettings) -> Unit,
    onToggleDynamicIcon: (Boolean) -> Unit,
    onToggleWallpaperPalette: () -> Unit,
    onToggleOledDynamicBg: (Boolean) -> Unit,
    onSelectFixedTheme: (String) -> Unit,
    onToggleHomeMode: (Boolean) -> Unit,
    onOpenDreamSettings: () -> Unit,
    onToggleKeepAlive: (Boolean) -> Unit,
    onToggleVoiceWake: (Boolean) -> Unit,
    onTriggerVoiceTalk: () -> Unit,
    onTestBubble: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isClosing by remember { mutableStateOf(false) }

    val settings = state.settings
    val dynamicSupported = KerfusThemeConfig.isDynamicSupported
    val dynamicPaletteActive = dynamicSupported && settings.themeId == KerfusThemeConfig.DYNAMIC_ID
    val dynamicIconEnabled = dynamicSupported && settings.useDynamicIcon
    val isDark = isSystemInDarkTheme()

    var moodSlider by remember(settings.mood) { mutableFloatStateOf(settings.mood.toFloat()) }

    // Buffered text drafts avoid writing DataStore on every single keystroke.
    var mqttHost by remember(settings.mqttHost) { mutableStateOf(settings.mqttHost) }
    var mqttPort by remember(settings.mqttPort) { mutableStateOf(settings.mqttPort.toString()) }
    var mqttUser by remember(settings.mqttUsername) { mutableStateOf(settings.mqttUsername) }
    var mqttPass by remember(settings.mqttPassword) { mutableStateOf(settings.mqttPassword) }
    var mqttTopic by remember(settings.mqttBaseTopic) { mutableStateOf(settings.mqttBaseTopic) }
    var mqttDiscovery by remember(settings.mqttDiscoveryPrefix) { mutableStateOf(settings.mqttDiscoveryPrefix) }
    var haUrl by remember(settings.haUrl) { mutableStateOf(settings.haUrl) }
    var haToken by remember(settings.haToken) { mutableStateOf(settings.haToken) }
    var wakeWords by remember(settings.wakeWords) { mutableStateOf(settings.wakeWords) }

    val commitNetworkFields: (Boolean) -> Unit = { reconnect ->
        val parsedPort = mqttPort.toIntOrNull()?.coerceIn(1, 65535) ?: 1883
        val tx: (UserSettings) -> UserSettings = { cur ->
            cur.copy(
                mqttHost = mqttHost.trim(),
                mqttPort = parsedPort,
                mqttUsername = mqttUser.trim(),
                mqttPassword = mqttPass,
                mqttBaseTopic = mqttTopic.trim().ifEmpty { "kerfus_ouo" },
                mqttDiscoveryPrefix = mqttDiscovery.trim().ifEmpty { "homeassistant" },
                haUrl = haUrl.trim(),
                haToken = haToken.trim(),
                wakeWords = wakeWords.trim(),
            )
        }
        if (reconnect) onSaveHaMqttAndReconnect(tx) else onUpdateSettings(tx)
    }

    val dismissWithAnimation: () -> Unit = {
        if (!isClosing) {
            isClosing = true
            commitNetworkFields(false)
            scope.launch {
                try {
                    sheetState.hide()
                } finally {
                    if (!sheetState.isVisible) {
                        onDismiss()
                    } else {
                        isClosing = false
                    }
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            commitNetworkFields(false)
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(onClick = dismissWithAnimation) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.cd_close),
                    )
                }
            }

            SectionTitle(stringResource(R.string.section_expressions))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (expr in Expression.entries) {
                    FilterChip(
                        selected = expr == state.currentExpr,
                        onClick = {
                            if (!isClosing) {
                                onSelectExpr(expr)
                                dismissWithAnimation()
                            }
                        },
                        label = { Text(stringResource(expr.labelRes)) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SectionTitle(stringResource(R.string.section_theme_icon))

            ToggleRow(
                title = stringResource(
                    if (dynamicSupported) R.string.label_dynamic_icon else R.string.label_dynamic_icon_unsupported
                ),
                checked = dynamicIconEnabled,
                enabled = dynamicSupported && !state.isApplyingIcon,
                onCheckedChange = onToggleDynamicIcon,
            )
            Text(
                text = stringResource(R.string.hint_dynamic_icon),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 6.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (preset in KerfusThemeConfig.FIXED_THEMES) {
                    val active = preset.id == settings.themeId
                    val presetLabel = stringResource(preset.labelRes)
                    val swatchInteraction = remember { MutableInteractionSource() }
                    val swatchPressed by swatchInteraction.collectIsPressedAsState()
                    val scale by animateFloatAsState(
                        targetValue = when {
                            swatchPressed -> 0.90f
                            active -> 1.08f
                            else -> 1.0f
                        },
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessHigh,
                        ),
                        label = "swatchScale_${preset.id}",
                    )
                    val borderWidth by animateDpAsState(
                        targetValue = if (active) 3.dp else 1.5.dp,
                        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
                        label = "swatchBorderW_${preset.id}",
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
                        label = "swatchBorderC_${preset.id}",
                    )
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .clip(CircleShape)
                            .background(Color(preset.fg))
                            .border(width = borderWidth, color = borderColor, shape = CircleShape)
                            .clickable(interactionSource = swatchInteraction, indication = null) {
                                onSelectFixedTheme(preset.id)
                            }
                            .semantics { contentDescription = presetLabel },
                    )
                }
                if (dynamicSupported) {
                    val mdyPreview = KerfusThemeConfig.resolveDynamic(
                        context = context,
                        darkTheme = isDark,
                        oledBlack = settings.oledDynamicBg,
                    )
                    val previewDotColor by animateColorAsState(
                        targetValue = Color(mdyPreview.fg),
                        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                        label = "mdyPreviewDot",
                    )
                    FilterChip(
                        selected = dynamicPaletteActive,
                        onClick = onToggleWallpaperPalette,
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(previewDotColor)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                            )
                        },
                        label = { Text(stringResource(R.string.chip_wallpaper)) },
                    )
                }
            }

            AnimatedVisibility(
                visible = dynamicPaletteActive,
                enter = expandVertically(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) +
                    fadeIn(tween(180, easing = FastOutSlowInEasing)),
                exit = shrinkVertically(tween(190, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) +
                    fadeOut(tween(130)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ToggleRow(
                        title = stringResource(R.string.label_dynamic_oled),
                        checked = settings.oledDynamicBg,
                        onCheckedChange = onToggleOledDynamicBg,
                    )
                    Text(
                        text = stringResource(R.string.hint_dynamic_oled),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }

            val hintRes = when {
                dynamicPaletteActive && settings.oledDynamicBg -> R.string.hint_palette_dynamic_oled
                dynamicPaletteActive -> R.string.hint_palette_dynamic
                else -> R.string.hint_palette_fixed
            }
            AnimatedContent(
                targetState = hintRes,
                transitionSpec = {
                    (fadeIn(tween(160, easing = FastOutSlowInEasing)) togetherWith
                        fadeOut(tween(110))).using(SizeTransform(clip = false))
                },
                label = "paletteHint",
            ) { resId ->
                Text(
                    text = stringResource(resId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SectionTitle(stringResource(R.string.section_interactions))

            ToggleRow(stringResource(R.string.toggle_lock_emotions), settings.lockEmotions) { v ->
                onUpdateSettings { it.copy(lockEmotions = v) }
            }
            ToggleRow(stringResource(R.string.toggle_static_mood), settings.staticMood) { v ->
                onUpdateSettings { it.copy(staticMood = v) }
            }
            ToggleRow(stringResource(R.string.toggle_disable_mouth_stretch), settings.disableMouthStretch) { v ->
                onUpdateSettings { it.copy(disableMouthStretch = v) }
            }
            ToggleRow(stringResource(R.string.toggle_disable_tilt_wink), settings.disableTiltWink) { v ->
                onUpdateSettings { it.copy(disableTiltWink = v) }
            }
            ToggleRow(stringResource(R.string.toggle_disable_shake), settings.disableShake) { v ->
                onUpdateSettings { it.copy(disableShake = v) }
            }
            ToggleRow(stringResource(R.string.toggle_allow_sleep), settings.allowSleep) { v ->
                onUpdateSettings { it.copy(allowSleep = v) }
            }
            ToggleRow(stringResource(R.string.toggle_keep_screen_on), settings.keepScreenOn) { v ->
                onUpdateSettings { it.copy(keepScreenOn = v) }
            }
            ToggleRow(stringResource(R.string.toggle_battery_link), settings.batteryLinkEnabled) { v ->
                onUpdateSettings { it.copy(batteryLinkEnabled = v) }
            }
            ToggleRow(stringResource(R.string.toggle_hide_corner_btn), settings.hideCornerBtn) { v ->
                onUpdateSettings { it.copy(hideCornerBtn = v) }
            }
            ToggleRow(stringResource(R.string.toggle_show_toast), settings.showToast) { v ->
                onUpdateSettings { it.copy(showToast = v) }
            }

            Spacer(modifier = Modifier.height(4.dp))
            SectionTitle(stringResource(R.string.label_mood_value, moodSlider.roundToInt().coerceIn(0, 20)))
            Slider(
                value = moodSlider,
                onValueChange = { value -> moodSlider = value.coerceIn(0f, 20f) },
                onValueChangeFinished = {
                    val rounded = moodSlider.roundToInt().coerceIn(0, 20)
                    moodSlider = rounded.toFloat()
                    onUpdateSettings { it.copy(mood = rounded) }
                },
                valueRange = 0f..20f,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SectionTitle(stringResource(R.string.section_system))

            ToggleRow(
                title = stringResource(R.string.toggle_home_mode),
                checked = settings.enableHomeLauncher,
                onCheckedChange = onToggleHomeMode,
            )
            HintText(stringResource(R.string.hint_home_mode))

            ActionRow(
                title = stringResource(R.string.toggle_dream_mode),
                hint = stringResource(R.string.hint_dream_mode),
                onClick = onOpenDreamSettings,
            )

            ToggleRow(
                title = stringResource(R.string.toggle_keep_alive),
                checked = settings.backgroundKeepAlive,
                onCheckedChange = onToggleKeepAlive,
            )
            HintText(stringResource(R.string.hint_keep_alive))

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SectionTitle(stringResource(R.string.section_ha_mqtt))

            ToggleRow(
                title = stringResource(R.string.toggle_mqtt_enabled),
                checked = settings.mqttEnabled,
                onCheckedChange = { enabled ->
                    commitNetworkFields(false)
                    onUpdateSettings { it.copy(mqttEnabled = enabled) }
                },
            )
            val statusRes = when (state.mqttStatus) {
                MqttStatus.OFF -> R.string.mqtt_status_off
                MqttStatus.CONNECTING -> R.string.mqtt_status_connecting
                MqttStatus.CONNECTED -> R.string.mqtt_status_connected
                MqttStatus.ERROR -> R.string.mqtt_status_error
            }
            HintText(stringResource(R.string.mqtt_status_fmt, stringResource(statusRes)))
            if (state.mqttStatus == MqttStatus.ERROR && state.mqttError.isNotBlank()) {
                Text(
                    text = state.mqttError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            AnimatedVisibility(
                visible = settings.mqttEnabled,
                enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(160)),
                exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(120)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = mqttHost,
                            onValueChange = { mqttHost = it },
                            label = { Text(stringResource(R.string.label_mqtt_host)) },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = mqttPort,
                            onValueChange = { mqttPort = it.filter(Char::isDigit).take(5) },
                            label = { Text(stringResource(R.string.label_mqtt_port)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    ToggleRow(stringResource(R.string.toggle_mqtt_tls), settings.mqttUseTls) { v ->
                        val nextPort = if (v && mqttPort == "1883") "8883" else if (!v && mqttPort == "8883") "1883" else mqttPort
                        mqttPort = nextPort
                        onUpdateSettings { it.copy(mqttUseTls = v, mqttPort = nextPort.toIntOrNull() ?: 1883) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = mqttUser,
                            onValueChange = { mqttUser = it },
                            label = { Text(stringResource(R.string.label_mqtt_user)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = mqttPass,
                            onValueChange = { mqttPass = it },
                            label = { Text(stringResource(R.string.label_mqtt_pass)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = mqttTopic,
                            onValueChange = { mqttTopic = it },
                            label = { Text(stringResource(R.string.label_mqtt_topic)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = mqttDiscovery,
                            onValueChange = { mqttDiscovery = it },
                            label = { Text(stringResource(R.string.label_mqtt_discovery)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    FilledTonalButton(onClick = { commitNetworkFields(true) }) {
                        Text(stringResource(R.string.action_mqtt_reconnect))
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            ToggleRow(stringResource(R.string.toggle_bubble_enabled), settings.bubbleEnabled) { v ->
                onUpdateSettings { it.copy(bubbleEnabled = v) }
            }
            ToggleRow(stringResource(R.string.toggle_tts_enabled), settings.ttsEnabled) { v ->
                onUpdateSettings { it.copy(ttsEnabled = v) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onTestBubble) {
                    Text(stringResource(R.string.action_test_bubble))
                }
                FilledTonalButton(
                    onClick = {
                        commitNetworkFields(false)
                        onTriggerVoiceTalk()
                    },
                ) {
                    Text(stringResource(R.string.action_voice_talk))
                }
            }

            ToggleRow(
                title = stringResource(R.string.toggle_voice_wake),
                checked = settings.voiceWakeEnabled,
                onCheckedChange = { enabled ->
                    commitNetworkFields(false)
                    onToggleVoiceWake(enabled)
                },
            )
            HintText(stringResource(R.string.hint_voice_wake))

            AnimatedVisibility(
                visible = settings.voiceWakeEnabled || settings.haUrl.isNotBlank() || settings.haToken.isNotBlank(),
                enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(160)),
                exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(120)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = haUrl,
                        onValueChange = { haUrl = it },
                        label = { Text(stringResource(R.string.label_ha_url)) },
                        placeholder = { Text("http://homeassistant.local:8123") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = haToken,
                        onValueChange = { haToken = it },
                        label = { Text(stringResource(R.string.label_ha_token)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = wakeWords,
                        onValueChange = { wakeWords = it },
                        label = { Text(stringResource(R.string.label_wake_words)) },
                        singleLine = false,
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HintText(stringResource(R.string.hint_ha_creds))
                }
            }

            Text(
                text = "github.com/ZGQ-inc/kerfus-pet · MIT / CC BY-NC-SA 4.0",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ZGQ-inc/kerfus-pet"))
                        )
                    }
                    .padding(top = 10.dp),
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ActionRow(
    title: String,
    hint: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        HintText(hint)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        KerfusSwitch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}
