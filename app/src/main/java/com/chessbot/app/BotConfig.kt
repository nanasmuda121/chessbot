package com.chessbot.app

import android.content.Context
import com.chessbot.app.chess.Piece

enum class PlayMode { AUTO, SUGGEST }

data class BotConfig(
    val playAsWhite: Boolean,
    val flipped: Boolean,
    val accuracy: Int,
    val skillLevel: Int,
    val moveTimeMs: Long,
    val mode: PlayMode = PlayMode.AUTO
) {
    val sideColor: Int get() = if (playAsWhite) Piece.WHITE else Piece.BLACK
}

object Prefs {
    private const val FILE = "chessbot_prefs"
    private const val KEY_CORNERS = "cal_corners"
    private const val KEY_W = "cal_w"
    private const val KEY_H = "cal_h"
    private const val KEY_BLACK = "play_black"
    private const val KEY_FLIPPED = "flipped"
    private const val KEY_ACCURACY = "accuracy"
    private const val KEY_SKILL = "skill"
    private const val KEY_MOVETIME = "movetime"
    private const val KEY_MODE = "mode"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun saveCalibration(ctx: Context, c: Calibration) {
        sp(ctx).edit()
            .putString(KEY_CORNERS, c.corners.joinToString(","))
            .putInt(KEY_W, c.screenW)
            .putInt(KEY_H, c.screenH)
            .apply()
    }

    fun loadCalibration(ctx: Context): Calibration? {
        val s = sp(ctx).getString(KEY_CORNERS, null) ?: return null
        val arr = s.split(",").mapNotNull { it.toFloatOrNull() }.toFloatArray()
        if (arr.size != 8) return null
        return Calibration(arr, sp(ctx).getInt(KEY_W, 0), sp(ctx).getInt(KEY_H, 0))
    }

    fun loadConfig(ctx: Context): BotConfig {
        val p = sp(ctx)
        return BotConfig(
            playAsWhite = !p.getBoolean(KEY_BLACK, false),
            flipped = p.getBoolean(KEY_FLIPPED, false),
            accuracy = p.getInt(KEY_ACCURACY, 75).coerceIn(70, 79),
            skillLevel = p.getInt(KEY_SKILL, 10).coerceIn(1, 20),
            moveTimeMs = p.getLong(KEY_MOVETIME, 600L)
        )
    }

    fun saveConfig(ctx: Context, c: BotConfig) {
        sp(ctx).edit()
            .putBoolean(KEY_BLACK, !c.playAsWhite)
            .putBoolean(KEY_FLIPPED, c.flipped)
            .putInt(KEY_ACCURACY, c.accuracy)
            .putInt(KEY_SKILL, c.skillLevel)
            .putLong(KEY_MOVETIME, c.moveTimeMs)
            .putString(KEY_MODE, c.mode.name)
            .apply()
    }

    fun loadConfig(ctx: Context): BotConfig {
        val p = sp(ctx)
        val mode = PlayMode.valueOf(p.getString(KEY_MODE, PlayMode.AUTO.name))
        return BotConfig(
            playAsWhite = !p.getBoolean(KEY_BLACK, false),
            flipped = p.getBoolean(KEY_FLIPPED, false),
            accuracy = p.getInt(KEY_ACCURACY, 75).coerceIn(70, 79),
            skillLevel = p.getInt(KEY_SKILL, 10).coerceIn(1, 20),
            moveTimeMs = p.getLong(KEY_MOVETIME, 600L),
            mode = mode
        )
    }
}
