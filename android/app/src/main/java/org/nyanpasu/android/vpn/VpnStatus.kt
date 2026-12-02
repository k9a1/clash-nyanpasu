package org.nyanpasu.android.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface VpnState {
    data object Idle : VpnState
    data object Connecting : VpnState
    data object Connected : VpnState
    data class Failed(val message: String) : VpnState
}

/** Bytes per second (speed) or bytes since start (totals). */
data class TrafficSample(val up: Long = 0L, val down: Long = 0L)

/**
 * Process-wide VPN status published by [NyanpasuVpnService] and observed by the UI.
 * The service and the activity live in the same process, so plain flows are enough.
 */
object VpnStatus {
    const val HISTORY_SIZE = 60

    private val _state = MutableStateFlow<VpnState>(VpnState.Idle)
    val state: StateFlow<VpnState> = _state.asStateFlow()

    private val _speed = MutableStateFlow(TrafficSample())
    val speed: StateFlow<TrafficSample> = _speed.asStateFlow()

    private val _total = MutableStateFlow(TrafficSample())
    val total: StateFlow<TrafficSample> = _total.asStateFlow()

    private val _history = MutableStateFlow<List<TrafficSample>>(emptyList())
    val history: StateFlow<List<TrafficSample>> = _history.asStateFlow()

    internal fun set(state: VpnState) {
        _state.value = state
        if (state !is VpnState.Connected) resetTraffic()
    }

    internal fun publishSpeed(sample: TrafficSample) {
        _speed.value = sample
        _history.update { (it + sample).takeLast(HISTORY_SIZE) }
    }

    internal fun publishTotal(sample: TrafficSample) {
        _total.value = sample
    }

    private fun resetTraffic() {
        _speed.value = TrafficSample()
        _total.value = TrafficSample()
        _history.value = emptyList()
    }
}
