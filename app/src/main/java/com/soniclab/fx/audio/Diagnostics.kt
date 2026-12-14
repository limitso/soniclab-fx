package com.soniclab.fx.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NativeBand(val hz: Float, val min: Float, val max: Float)
object Diagnostics {
    private val _bands = MutableStateFlow<List<NativeBand>>(emptyList())
    val bands = _bands.asStateFlow()
    fun publishBands(value: List<NativeBand>) { _bands.value = value }
    private val _report = MutableStateFlow("Service arrêté")
    val report = _report.asStateFlow()
    fun publish(text: String) { _report.value = text }
}
