package moe.chenxy.oppopods.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight

@Composable
internal fun EarphoneFeatureLink(title: Int, summary: Int? = null, enabled: Boolean = true, onOpen: () -> Unit) {
    BasicComponent(
        title = stringResource(title),
        summary = summary?.let { stringResource(it) },
        enabled = enabled,
        onClick = onOpen,
        endActions = { Icon(MiuixIcons.Basic.ArrowRight, contentDescription = null) },
    )
}
