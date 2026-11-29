package moe.chenxy.oppopods.ui.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.artwork.EarphonePref
import moe.chenxy.oppopods.artwork.ui.ArtworkPicker
import moe.chenxy.oppopods.artwork.ui.EarphoneArtworkCard
import moe.chenxy.oppopods.pods.CalibrationCapability
import moe.chenxy.oppopods.ui.components.EarphoneFeatureLink
import moe.chenxy.oppopods.ui.components.AppearanceCard
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun MoreEarphoneFeaturesPage(
    contentPadding: PaddingValues,
    capability: CalibrationCapability,
    address: String,
    name: String,
    productId: String?,
    color: Int?,
    artworkPicker: ArtworkPicker,
    earphone: EarphonePref?,
    onOpenFitTest: () -> Unit,
    onOpenHearing: () -> Unit,
    onOpenAudio: (() -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding),
    ) {
        if (capability.canCalibrate) {
            SmallTitle(text = stringResource(R.string.earphone_hearing_tools))
            AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp)) {
                if (capability.fitDetection) {
                    EarphoneFeatureLink(R.string.fit_detection_title, R.string.fit_detection_summary, onOpen = onOpenFitTest)
                }
                if (capability.hearingEnhancement) {
                    EarphoneFeatureLink(R.string.hearing_title, R.string.hearing_summary, onOpen = onOpenHearing)
                }
            }
        }
        if (onOpenAudio != null) {
            SmallTitle(text = stringResource(R.string.earphone_audio_parameters))
            AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp)) {
                EarphoneFeatureLink(R.string.a2dp_settings_title, R.string.a2dp_settings_summary, onOpen = onOpenAudio)
            }
        }
        SmallTitle(text = stringResource(R.string.earphone_artwork_group))
        EarphoneArtworkCard(address, name, productId, color, earphone, artworkPicker)
    }
}
