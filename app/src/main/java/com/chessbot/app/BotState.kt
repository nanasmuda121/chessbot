package com.chessbot.app

import kotlinx.coroutines.flow.MutableStateFlow

object BotState {
    val running = MutableStateFlow(false)
    val status = MutableStateFlow("Belum aktif")
    val lastMove = MutableStateFlow("-")
    val suggestion = MutableStateFlow("-")
    val eval = MutableStateFlow("-")
    val fen = MutableStateFlow("")
    val accuracy = MutableStateFlow("-")
    val moves = MutableStateFlow<List<String>>(emptyList())
    val calibrated = MutableStateFlow(false)
    val serviceConnected = MutableStateFlow(false)
    val engineReady = MutableStateFlow(false)
}
