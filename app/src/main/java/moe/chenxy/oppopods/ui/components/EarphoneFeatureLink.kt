package moe.chenxy.oppopods.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent

@Composable
internal fun EarphoneFeatureLink(title: Int, summary: Int? = null, enabled: Boolean = true, onOpen: () -> Unit) {
    BasicComponent(
        title = stringResource(title),
        summary = summary?.let { stringResource(it) },
        enabled = enabled,
        onClick = onOpen,
        endActions = { PreferenceArrowIcon() },
    )
}
