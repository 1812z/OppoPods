package moe.chenxy.oppopods.pods

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class FindEarbudsState {
    IDLE, STARTING, RINGING, STOPPING,
}

/** Owns the find command and its timer for a single RFCOMM connection. */
internal class FindEarbudsController(
    private val send: (ByteArray) -> Unit,
    private val onStateChanged: (FindEarbudsState, Boolean) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val commandLock = Mutex()
    private var autoStop: Job? = null
    private var bothInCase = false
    @Volatile private var acknowledgement: CompletableDeferred<Int>? = null

    @Volatile var state = FindEarbudsState.IDLE
        private set

    fun setRinging(ring: Boolean, onComplete: ((Boolean) -> Unit)? = null) {
        scope.launch {
            if (!ring && onComplete != null) {
                // The card can be dismissed while its start command is still awaiting an acknowledgement.
                commandLock.lock()
            } else if (!commandLock.tryLock()) {
                onComplete?.invoke(false)
                return@launch
            }
            val reachedRequestedState = try {
                if (ring && state == FindEarbudsState.IDLE) start()
                if (!ring && state == FindEarbudsState.RINGING) stop()
                if (ring) state == FindEarbudsState.RINGING else state == FindEarbudsState.IDLE
            } finally {
                commandLock.unlock()
            }
            onComplete?.invoke(reachedRequestedState)
        }
    }

    fun onPacket(packet: ByteArray) {
        val pending = acknowledgement ?: return
        CalibrationProtocol.parseSetAck(packet, Cmd.FIND_EARBUDS)?.let { pending.complete(it) }
    }

    fun onWearStatus(wear: WearStatus) {
        scope.launch {
            val wasDocked = bothInCase
            bothInCase = wear.left == WearState.IN_CASE && wear.right == WearState.IN_CASE
            if (bothInCase && !wasDocked) {
                commandLock.withLock {
                    if (bothInCase && state == FindEarbudsState.RINGING) stop()
                }
            }
        }
    }

    fun close() {
        scope.cancel()
    }

    private suspend fun start() {
        publish(FindEarbudsState.STARTING)
        if (!sendCommand(true)) {
            // The earphones may have started even if the acknowledgement was lost.
            sendCommand(false)
            publish(FindEarbudsState.IDLE, failed = true)
            return
        }
        publish(FindEarbudsState.RINGING)
        autoStop = scope.launch {
            delay(50_000)
            commandLock.withLock {
                if (state == FindEarbudsState.RINGING) stop(timedOut = true)
            }
        }
        if (bothInCase) stop()
    }

    private suspend fun stop(timedOut: Boolean = false) {
        publish(FindEarbudsState.STOPPING)
        val stopped = sendCommand(false)
        if (stopped || timedOut) {
            if (!timedOut) autoStop?.cancel()
            autoStop = null
            publish(FindEarbudsState.IDLE, failed = !stopped)
        } else {
            publish(FindEarbudsState.RINGING, failed = true)
        }
    }

    private suspend fun sendCommand(ring: Boolean): Boolean {
        val pending = CompletableDeferred<Int>()
        acknowledgement = pending
        return try {
            withContext(Dispatchers.IO) { send(OppoPackets.buildFindEarbuds(ring)) }
            withTimeoutOrNull(3_000) { pending.await() } == 0
        } catch (_: IOException) {
            false
        } finally {
            acknowledgement = null
        }
    }

    private fun publish(next: FindEarbudsState, failed: Boolean = false) {
        state = next
        onStateChanged(next, failed)
    }
}
