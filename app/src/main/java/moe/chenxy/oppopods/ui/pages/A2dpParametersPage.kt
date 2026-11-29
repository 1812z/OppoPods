package moe.chenxy.oppopods.ui.pages

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import moe.chenxy.oppopods.R
import moe.chenxy.oppopods.bluetooth.ACTION_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.ACTION_AUDIO_PARAMETER_RESULT
import moe.chenxy.oppopods.bluetooth.ACTION_CHANGE_AUDIO_PARAMETERS
import moe.chenxy.oppopods.bluetooth.ACTION_QUERY_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.A2dpLockState
import moe.chenxy.oppopods.bluetooth.A2dpStatus
import moe.chenxy.oppopods.bluetooth.supportsLhdcQuality
import moe.chenxy.oppopods.bluetooth.AudioParameterCommand
import moe.chenxy.oppopods.bluetooth.AudioParameterReply
import moe.chenxy.oppopods.bluetooth.AudioParameterResult
import moe.chenxy.oppopods.bluetooth.EXTRA_AUDIO_PARAMETER_COMMAND
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_ADDRESS
import moe.chenxy.oppopods.bluetooth.EXTRA_A2DP_STATUS
import moe.chenxy.oppopods.bluetooth.LeAudioFormat
import moe.chenxy.oppopods.bluetooth.LeAudioStatus
import moe.chenxy.oppopods.bluetooth.MediaTransport
import moe.chenxy.oppopods.bluetooth.activeMediaTransport
import moe.chenxy.oppopods.bluetooth.leAudioRatesHz
import moe.chenxy.oppopods.config.A2dpPreference
import moe.chenxy.oppopods.config.A2dpPreferences
import moe.chenxy.oppopods.config.A2dpPreferences.BITS_16
import moe.chenxy.oppopods.config.A2dpPreferences.BITS_24
import moe.chenxy.oppopods.config.A2dpPreferences.BITS_32
import moe.chenxy.oppopods.config.A2dpPreferences.RATE_48_KHZ
import moe.chenxy.oppopods.config.A2dpPreferences.RATE_192_KHZ
import moe.chenxy.oppopods.ui.components.AppearanceCard
import moe.chenxy.oppopods.ui.components.AppearanceDropdown
import moe.chenxy.oppopods.ui.components.AppearanceItemMargin
import moe.chenxy.oppopods.ui.components.AppearanceTextField
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle

private enum class AudioRequestState { PENDING, APPLIED, UNAVAILABLE, UNSUPPORTED, INACTIVE, FAILED }

@Composable
internal fun A2dpParametersPage(
    padding: PaddingValues,
    address: String,
    name: String,
    service: XposedService?,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(A2dpPreferences.PREFS_NAME, Context.MODE_PRIVATE) }
    var savedA2dp by remember(address, prefs) {
        mutableStateOf(A2dpPreferences.load(prefs)[address]?.copy(revision = 0) ?: A2dpPreference())
    }
    var a2dpDraft by remember(address, prefs) { mutableStateOf(savedA2dp) }
    var leDraft by remember(address) { mutableStateOf(LeAudioFormat()) }
    var leOctetsText by remember(address) { mutableStateOf("") }
    var snapshot by remember(address) { mutableStateOf<A2dpStatus?>(null) }
    var receivedAt by remember(address) { mutableLongStateOf(0L) }
    var timedOut by remember(address) { mutableStateOf(false) }
    var pending by remember(address) { mutableStateOf<AudioParameterCommand?>(null) }
    var acknowledged by remember(address) { mutableStateOf(false) }
    var feedback by remember(address) { mutableStateOf<AudioRequestState?>(null) }
    var feedbackForTransport by remember(address) { mutableStateOf(false) }
    val json = remember { Json { ignoreUnknownKeys = true } }

    fun send(command: AudioParameterCommand) {
        pending = command
        acknowledged = false
        feedback = AudioRequestState.PENDING
        feedbackForTransport = command.transport != null
        val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
        context.sendBroadcast(Intent(ACTION_CHANGE_AUDIO_PARAMETERS).apply {
            setPackage("com.android.bluetooth")
            putExtra(EXTRA_A2DP_ADDRESS, address)
            putExtra(EXTRA_AUDIO_PARAMETER_COMMAND, json.encodeToString(command))
        }, null, options.toBundle())
    }

    DisposableEffect(context, address) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getStringExtra(EXTRA_A2DP_ADDRESS) != address) return
                when (intent.action) {
                    ACTION_A2DP_STATUS -> {
                        val raw = intent.getStringExtra(EXTRA_A2DP_STATUS) ?: return
                        snapshot = runCatching { json.decodeFromString<A2dpStatus>(raw) }.getOrNull() ?: return
                        receivedAt = SystemClock.elapsedRealtime()
                        timedOut = false
                    }
                    ACTION_AUDIO_PARAMETER_RESULT -> {
                        val raw = intent.getStringExtra(EXTRA_AUDIO_PARAMETER_COMMAND) ?: return
                        val reply = runCatching { json.decodeFromString<AudioParameterReply>(raw) }.getOrNull() ?: return
                        if (reply.id != pending?.id) return
                        if (reply.result == AudioParameterResult.SUBMITTED) {
                            acknowledged = true
                        } else {
                            pending = null
                            feedback = when (reply.result) {
                                AudioParameterResult.UNAVAILABLE -> AudioRequestState.UNAVAILABLE
                                AudioParameterResult.UNSUPPORTED -> AudioRequestState.UNSUPPORTED
                                AudioParameterResult.INACTIVE -> AudioRequestState.INACTIVE
                                AudioParameterResult.FAILED, AudioParameterResult.SUBMITTED -> AudioRequestState.FAILED
                            }
                        }
                    }
                }
            }
        }
        context.registerReceiver(
            receiver,
            IntentFilter(ACTION_A2DP_STATUS).apply { addAction(ACTION_AUDIO_PARAMETER_RESULT) },
            "android.permission.BLUETOOTH_PRIVILEGED", null, Context.RECEIVER_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    LaunchedEffect(context, address) {
        val startedAt = SystemClock.elapsedRealtime()
        while (true) {
            if (SystemClock.elapsedRealtime() - maxOf(receivedAt, startedAt) >= 6_000) {
                snapshot = null
                timedOut = true
            }
            context.sendBroadcast(Intent(ACTION_QUERY_A2DP_STATUS).apply {
                setPackage("com.android.bluetooth")
                putExtra(EXTRA_A2DP_ADDRESS, address)
            })
            delay(2_000)
        }
    }
    LaunchedEffect(pending?.id) {
        if (pending != null) {
            delay(10_000)
            pending = null
            feedback = AudioRequestState.FAILED
        }
    }

    val status = snapshot
    val le = status?.leAudio
    val activeTransport = status?.activeMediaTransport()
    LaunchedEffect(status, pending, acknowledged) {
        val command = pending ?: return@LaunchedEffect
        if (!acknowledged || receivedAt < command.id) return@LaunchedEffect
        val confirmed = when {
            command.output != null -> le?.active == true && le.codecType == command.outputCodecType &&
                le.output?.let(command.output::matches) == true
            command.transport != null -> command.transport == activeTransport && command.transport == le?.preferredTransport
            else -> false
        }
        if (confirmed) {
            pending = null
            feedback = AudioRequestState.APPLIED
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)) {
        SmallTitle(name.ifBlank { stringResource(R.string.a2dp_connection_status) })
        AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp)) {
            BasicComponent(
                title = stringResource(R.string.bluetooth_audio_active_route),
                summary = activeTransport?.let { transportLabel(it) }
                    ?: stringResource(
                        if (status?.hasMediaRoute != true && status?.active == true && le?.active == true) {
                            R.string.bluetooth_audio_both_active
                        } else R.string.a2dp_unknown
                    ),
            )
            if (le?.canSwitchTransport == true) {
                val choices = listOf(null, MediaTransport.A2DP, MediaTransport.LE_AUDIO)
                AppearanceDropdown(
                    title = stringResource(R.string.bluetooth_audio_preferred_route),
                    items = choices.map { it?.let { value -> transportLabel(value) } ?: stringResource(R.string.a2dp_unknown) },
                    selectedIndex = choices.indexOf(le.preferredTransport),
                    enabled = pending == null,
                    onSelectedIndexChange = { index ->
                        val selected = choices[index] ?: return@AppearanceDropdown
                        if (selected != le.preferredTransport || selected != activeTransport) {
                            send(AudioParameterCommand(SystemClock.elapsedRealtime(), transport = selected))
                        }
                    },
                )
            }
            if (feedbackForTransport) {
                feedback?.let { BasicComponent(title = stringResource(it.label())) }
            }
        }

        A2dpControls(
            status = status,
            showControls = activeTransport == MediaTransport.A2DP,
            timedOut = timedOut,
            saved = savedA2dp,
            draft = a2dpDraft,
            updateDraft = { a2dpDraft = it },
            canSave = pending == null,
            hasPreferenceService = service != null,
            onSave = {
                A2dpPreferences.update(prefs, service, address, a2dpDraft)
                savedA2dp = a2dpDraft
            },
        )
        LeAudioControls(
            status = le,
            showControls = activeTransport == MediaTransport.LE_AUDIO,
            waitingForStatus = status == null && !timedOut,
            timedOut = timedOut,
            draft = leDraft,
            updateDraft = {
                leDraft = it
                feedback = null
            },
            octetsText = leOctetsText,
            updateOctets = {
                leOctetsText = it
                feedback = null
            },
            canSend = pending == null,
            feedback = feedback.takeUnless { feedbackForTransport },
            onApply = {
                val codecType = le?.codecType
                if (codecType != null) {
                    send(AudioParameterCommand(SystemClock.elapsedRealtime(), output = it, outputCodecType = codecType))
                }
            },
        )
    }
}

@Composable
private fun A2dpControls(
    status: A2dpStatus?,
    showControls: Boolean,
    timedOut: Boolean,
    saved: A2dpPreference,
    draft: A2dpPreference,
    updateDraft: (A2dpPreference) -> Unit,
    canSave: Boolean,
    hasPreferenceService: Boolean,
    onSave: () -> Unit,
) {
    val state = when {
        timedOut -> A2dpLockState.UNAVAILABLE
        status == null -> A2dpLockState.WAITING
        status.state == A2dpLockState.UNAVAILABLE || status.state == A2dpLockState.DISCONNECTED -> status.state
        status.requestedRate != saved.rate || status.requestedBits != saved.bits ||
            status.requestedCodecId != saved.codecId || status.requestedChannel != saved.channel ||
            status.requestedLhdcQuality != saved.lhdcQuality -> A2dpLockState.WAITING
        else -> status.state
    }
    val current = status?.takeIf { it.codecId != null || it.rate != 0 }
    val options = status?.codecs.orEmpty()
    val codecs = listOf(null) + options.map { it.id } + listOfNotNull(draft.codecId).filter { id -> options.none { it.id == id } }
    val effectiveId = draft.codecId ?: current?.codecId
    val option = options.firstOrNull { it.id == effectiveId }
    val formats = option?.formats.orEmpty()
    val lhdcAbr = option?.lhdcAbr
    val sameCodec = effectiveId == current?.codecId
    fun effectiveChannel(value: Int) = value.takeIf { it != 0 } ?: if (sameCodec) current?.channel ?: 0 else 0
    val canEdit = status?.canApply == true && options.isNotEmpty()
    val compatibleFormats = formats.filter { it.supports(draft.rate, draft.bits, effectiveChannel(draft.channel)) }
    val compatible = compatibleFormats.any { it.supportsLhdcQuality(draft.lhdcQuality, lhdcAbr) }

    SmallTitle(stringResource(R.string.bluetooth_audio_a2dp))
    AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp)) {
        BasicComponent(
            title = stringResource(state.label(saved.rate)),
            summary = current?.let {
                listOfNotNull(
                    it.codec ?: stringResource(R.string.a2dp_unknown),
                    rateLabel(it.rate, current = true),
                    bitDepthLabel(it.bits),
                    channelLabel(it.channel),
                    it.lhdcQuality?.let { quality ->
                        lhdcQualityLabel(
                            quality, options.firstOrNull { option -> option.id == it.codecId }?.lhdcAbr, it.rate,
                        )
                    },
                ).joinToString(" · ")
            },
        )
        if (!showControls) return@AppearanceCard
        if (options.isEmpty() && saved.followsSystem && current != null) {
            BasicComponent(title = stringResource(R.string.bluetooth_audio_no_selectable_config))
        }
        if (options.isNotEmpty() || !saved.followsSystem) {
            if (draft != saved) {
                BasicComponent(title = stringResource(R.string.bluetooth_audio_draft))
            } else if (!hasPreferenceService && !saved.followsSystem) {
                BasicComponent(title = stringResource(R.string.a2dp_sync_pending))
            }
            AppearanceDropdown(
                title = stringResource(R.string.bluetooth_audio_codec),
                items = codecs.map { id ->
                    if (id == null) stringResource(R.string.a2dp_follow_system)
                    else options.firstOrNull { it.id == id }?.name ?: id
                },
                selectedIndex = codecs.indexOf(draft.codecId),
                enabled = canEdit,
                onSelectedIndexChange = { index -> updateDraft(A2dpPreference(codecId = codecs[index])) },
            )
            if (formats.isNotEmpty()) {
                AudioFlagDropdown(
                    R.string.a2dp_target_rate,
                    A2dpPreferences.rates.filter { rate -> formats.any { it.supports(rate, draft.bits, effectiveChannel(draft.channel)) } },
                    draft.rate, canEdit, { rateLabel(it) },
                ) { updateDraft(draft.copy(rate = it)) }
                AudioFlagDropdown(
                    R.string.a2dp_target_bits,
                    A2dpPreferences.bitDepths.filter { bits -> formats.any { it.supports(draft.rate, bits, effectiveChannel(draft.channel)) } },
                    draft.bits, canEdit, { bitDepthLabel(it) },
                ) { updateDraft(draft.copy(bits = it)) }
                AudioFlagDropdown(
                    R.string.bluetooth_audio_channels,
                    A2dpPreferences.channelModes.filter { channels -> formats.any { it.supports(draft.rate, draft.bits, channels) } },
                    draft.channel, canEdit, { channelLabel(it) },
                ) { updateDraft(draft.copy(channel = it)) }
                if (lhdcAbr != null) {
                    AudioFlagDropdown(
                        R.string.bluetooth_audio_lhdc_quality,
                        (4..lhdcAbr).filter { index ->
                            compatibleFormats.any { it.supportsLhdcQuality(index, lhdcAbr) }
                        },
                        draft.lhdcQuality ?: 0, canEdit, {
                            val rate = draft.rate.takeIf { it != 0 } ?: if (sameCodec) current?.rate ?: 0 else 0
                            lhdcQualityLabel(it, lhdcAbr, rate)
                        },
                    ) { index ->
                        updateDraft(draft.copy(
                            codecId = if (index == 0) draft.codecId else effectiveId,
                            lhdcQuality = index.takeUnless { it == 0 },
                        ))
                    }
                }
            }
            BasicComponent(
                title = stringResource(R.string.a2dp_apply_now),
                insideMargin = AppearanceItemMargin,
                enabled = canSave && ((canEdit && compatible && !draft.followsSystem) || (draft.followsSystem && !saved.followsSystem)),
                onClick = onSave,
            )
            if (!saved.followsSystem && !canEdit) {
                BasicComponent(
                    title = stringResource(R.string.bluetooth_audio_clear_preference),
                    enabled = canSave && !draft.followsSystem,
                    onClick = { updateDraft(A2dpPreference()) },
                )
            }
        }
    }
}

@Composable
private fun LeAudioControls(
    status: LeAudioStatus?,
    showControls: Boolean,
    waitingForStatus: Boolean,
    timedOut: Boolean,
    draft: LeAudioFormat,
    updateDraft: (LeAudioFormat) -> Unit,
    octetsText: String,
    updateOctets: (String) -> Unit,
    canSend: Boolean,
    feedback: AudioRequestState?,
    onApply: (LeAudioFormat) -> Unit,
) {
    val output = status?.output
    val capabilities = status?.selectable.orEmpty()
    val octets = if (octetsText.isEmpty()) 0 else octetsText.toIntOrNull() ?: -1
    val rawRequest = draft.copy(octets = octets)
    val bitrateContext = output?.let(draft::withBitrateContext) ?: draft
    val request = if (octets > 0) bitrateContext.copy(octets = octets) else rawRequest
    val stateLabel = when {
        timedOut -> R.string.a2dp_state_unavailable
        waitingForStatus -> R.string.a2dp_state_waiting
        status?.connected != true -> R.string.bluetooth_audio_le_disconnected
        !status.active -> R.string.bluetooth_audio_le_inactive
        output == null -> R.string.a2dp_state_waiting
        else -> R.string.bluetooth_audio_le_active
    }
    SmallTitle(stringResource(R.string.bluetooth_audio_le))
    AppearanceCard(modifier = Modifier.padding(horizontal = 12.dp)) {
        BasicComponent(
            title = stringResource(stateLabel),
            summary = output?.let {
                listOfNotNull(
                    status.codecName ?: stringResource(R.string.a2dp_unknown),
                    leRateLabel(it.rate),
                    leBitDepthLabel(it.bits),
                    channelLabel(it.channels),
                    frameLabel(it.frameDuration),
                    octetLabel(it.octets),
                    it.bitrateKbps()?.let { bitrate -> stringResource(R.string.bluetooth_audio_le_bitrate, bitrate) },
                ).joinToString(" · ")
            },
        )
        if (!showControls) return@AppearanceCard

        if (status?.canApply == true && capabilities.isNotEmpty()) {
            AudioFlagDropdown(
                R.string.a2dp_target_rate,
                leAudioRatesHz.indices.map { 1 shl it }.filter { rate -> capabilities.any { it.supports(draft.copy(rate = rate)) } },
                draft.rate, canSend, { leRateLabel(it) },
            ) { updateDraft(draft.copy(rate = it)) }
            AudioFlagDropdown(
                R.string.a2dp_target_bits,
                listOf(1, 2, 8).filter { bits -> capabilities.any { it.supports(draft.copy(bits = bits)) } },
                draft.bits, canSend, { leBitDepthLabel(it) },
            ) { updateDraft(draft.copy(bits = it)) }
            AudioFlagDropdown(
                R.string.bluetooth_audio_channels,
                listOf(1, 2).filter { channels -> capabilities.any { it.supports(draft.copy(channels = channels)) } },
                draft.channels, canSend, { channelLabel(it) },
            ) { updateDraft(draft.copy(channels = it)) }
            AudioFlagDropdown(
                R.string.bluetooth_audio_frame_duration,
                listOf(1, 2).filter { duration -> capabilities.any { it.supports(draft.copy(frameDuration = duration)) } },
                draft.frameDuration, canSend, { frameLabel(it) },
            ) { updateDraft(draft.copy(frameDuration = it)) }

            val ranges = capabilities.filter { it.supports(bitrateContext) }
                .mapNotNull { it.octetRange }.distinct()
            if (ranges.isNotEmpty() || octetsText.isNotEmpty()) {
                val rangeLabel = ranges.joinToString(" / ") {
                    if (it.first == it.last) "${it.first}" else "${it.first}–${it.last}"
                }
                AppearanceTextField(
                    value = octetsText,
                    onValueChange = { value -> if (value.length <= 5 && value.all { it in '0'..'9' }) updateOctets(value) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    enabled = canSend,
                    label = stringResource(R.string.bluetooth_audio_octets_input, rangeLabel),
                    singleLine = true,
                    useLabelAsPlaceholder = true,
                )
            }
            if (request.octets > 0 && capabilities.any { it.supports(request) }) {
                request.bitrateKbps()?.let {
                    BasicComponent(title = stringResource(R.string.bluetooth_audio_le_target_bitrate, it))
                }
            }
            BasicComponent(
                title = stringResource(R.string.a2dp_apply_now),
                insideMargin = AppearanceItemMargin,
                enabled = canSend && request != LeAudioFormat() && capabilities.any { it.supports(request) },
                onClick = { onApply(request) },
            )
        }
        feedback?.let { BasicComponent(title = stringResource(it.label())) }
    }
}

@Composable
private fun AudioFlagDropdown(
    title: Int,
    supported: List<Int>,
    selected: Int,
    enabled: Boolean,
    label: @Composable (Int) -> String,
    onSelect: (Int) -> Unit,
) {
    if (supported.isEmpty() && selected == 0) return
    val values = (listOf(0) + supported + selected).distinct()
    AppearanceDropdown(
        title = stringResource(title),
        items = values.map { if (it == 0) stringResource(R.string.a2dp_follow_system) else label(it) },
        selectedIndex = values.indexOf(selected),
        enabled = enabled,
        onSelectedIndexChange = { onSelect(values[it]) },
    )
}

@Composable
private fun transportLabel(transport: MediaTransport): String = stringResource(
    if (transport == MediaTransport.A2DP) R.string.bluetooth_audio_a2dp else R.string.bluetooth_audio_le,
)

@Composable
private fun channelLabel(channel: Int): String = stringResource(
    when (channel) {
        1 -> R.string.a2dp_mono
        2 -> R.string.a2dp_stereo
        else -> R.string.a2dp_unknown
    },
)

@Composable
private fun leRateLabel(rate: Int): String {
    val hz = leAudioRatesHz.getOrNull(rate.takeIf { it > 0 && it.countOneBits() == 1 }?.countTrailingZeroBits() ?: -1)
    return if (hz == null) stringResource(R.string.a2dp_unknown)
    else stringResource(R.string.bluetooth_audio_rate_hz, hz)
}

@Composable
private fun leBitDepthLabel(bits: Int): String =
    bitDepthLabel(if (bits == 8) BITS_32 else if (bits == BITS_32) 0 else bits)

@Composable
private fun frameLabel(duration: Int): String = stringResource(
    when (duration) {
        1 -> R.string.bluetooth_audio_frame_75
        2 -> R.string.bluetooth_audio_frame_10
        else -> R.string.a2dp_unknown
    },
)

@Composable
private fun lhdcQualityLabel(index: Int, abr: Int?, rate: Int): String {
    if (index == abr) return stringResource(R.string.bluetooth_audio_lhdc_abr)
    if (abr == 9) {
        val target = when (index) {
            4 -> "320"
            5 -> "400"
            6 -> when (rate) {
                0 -> "480/500"
                1 -> "480"
                else -> "500"
            }
            7 -> "900"
            8 -> "1000"
            else -> null
        }
        if (target != null) return stringResource(R.string.bluetooth_audio_lhdc_target_bitrate, target)
    }
    return stringResource(R.string.bluetooth_audio_lhdc_quality_index, index)
}

@Composable
private fun octetLabel(octets: Int): String =
    if (octets > 0) stringResource(R.string.bluetooth_audio_octets, octets) else stringResource(R.string.a2dp_unknown)

private fun AudioRequestState.label(): Int = when (this) {
    AudioRequestState.PENDING -> R.string.a2dp_state_applying
    AudioRequestState.APPLIED -> R.string.a2dp_state_locked
    AudioRequestState.UNAVAILABLE -> R.string.a2dp_state_unavailable
    AudioRequestState.UNSUPPORTED -> R.string.bluetooth_audio_unsupported
    AudioRequestState.INACTIVE -> R.string.bluetooth_audio_inactive
    AudioRequestState.FAILED -> R.string.a2dp_state_failed
}

@Composable
private fun rateLabel(rate: Int, current: Boolean = false): String = stringResource(
    when (rate) {
        0 -> if (current) R.string.a2dp_unknown else R.string.a2dp_follow_system
        1 -> R.string.a2dp_rate_44
        RATE_48_KHZ -> R.string.a2dp_rate_48
        4 -> R.string.a2dp_rate_88
        8 -> R.string.a2dp_rate_96
        16 -> R.string.bluetooth_audio_rate_176
        RATE_192_KHZ -> R.string.a2dp_rate_192
        else -> R.string.a2dp_unknown
    },
)

@Composable
private fun bitDepthLabel(bits: Int): String = when (bits) {
    BITS_16 -> stringResource(R.string.a2dp_bit_depth, 16)
    BITS_24 -> stringResource(R.string.a2dp_bit_depth, 24)
    BITS_32 -> stringResource(R.string.a2dp_bit_depth, 32)
    else -> stringResource(R.string.a2dp_unknown)
}

private fun A2dpLockState.label(targetRate: Int) = when (this) {
    A2dpLockState.DISCONNECTED -> R.string.a2dp_state_disconnected
    A2dpLockState.WAITING -> R.string.a2dp_state_waiting
    A2dpLockState.INACTIVE -> R.string.a2dp_state_inactive
    A2dpLockState.SHARED -> R.string.a2dp_state_shared
    A2dpLockState.SYSTEM -> R.string.a2dp_follow_system
    A2dpLockState.LOCKED -> R.string.a2dp_state_locked
    A2dpLockState.UNSUPPORTED -> R.string.a2dp_state_unsupported
    A2dpLockState.UNSUPPORTED_RATE -> if (targetRate > RATE_48_KHZ) {
        R.string.a2dp_state_unsupported_hi_res
    } else {
        R.string.a2dp_state_unsupported_rate
    }
    A2dpLockState.UNSUPPORTED_BITS -> R.string.a2dp_state_unsupported_bits
    A2dpLockState.UNSUPPORTED_COMBINATION -> R.string.a2dp_state_unsupported_combination
    A2dpLockState.APPLYING -> R.string.a2dp_state_applying
    A2dpLockState.FAILED -> R.string.a2dp_state_failed
    A2dpLockState.UNAVAILABLE -> R.string.a2dp_state_unavailable
}
