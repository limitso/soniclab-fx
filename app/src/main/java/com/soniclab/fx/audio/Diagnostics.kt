package com.soniclab.fx.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object Diagnostics {
    private val _report = MutableStateFlow("Service arrêté")
    val report = _report.asStateFlow()
    fun publish(text: String) { _report.value = text }
}
