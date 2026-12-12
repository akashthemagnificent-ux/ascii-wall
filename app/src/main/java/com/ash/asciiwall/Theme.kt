package com.ash.asciiwall

/**
 * The locked design in one place. Every colour, radius, space and type size the
 * app uses is here, and no screen file writes a raw value of its own.
 */
object Theme {

    // ---- colours ---------------------------------------------------------
    const val SCREEN = 0xFF06060A.toInt()
    const val CARD = 0xFF121218.toInt()
    const val RAISED = 0xFF18181F.toInt()
    const val HAIRLINE = 0xFF26262F.toInt()
    const val TEXT = 0xFFF2F2F5.toInt()
    const val MUTED = 0xFF8B8B98.toInt()
    const val ACCENT = 0xFFC8FF4D.toInt()
    const val ON_ACCENT = 0xFF06060A.toInt()

    /** The scrim that sits over the page behind a sheet. */
    const val SCRIM = 0xB306060A.toInt()

    /** A quiet fill for the nav pill and the selected chip rings. */
    const val ACCENT_WASH = 0x24C8FF4D

    /** 40 % muted, used for the sheet grab handle and quiet icons. */
    const val HANDLE = 0x668B8B98

    // ---- radii (dp) ------------------------------------------------------
    const val R_CARD = 20
    const val R_HERO = 28
    const val R_PILL = 999
    const val R_SHEET = 26
    const val R_ART = 14
    const val R_HERO_ART = 22
    const val R_CHIP = 12

    // ---- space (dp) ------------------------------------------------------
    const val S4 = 4
    const val S8 = 8
    const val S12 = 12
    const val S16 = 16
    const val S20 = 20
    const val S24 = 24
    const val S32 = 32

    /** Page side margin and the card inner padding. */
    const val MARGIN = 20
    const val PAD = 16

    // ---- type (sp) -------------------------------------------------------
    const val DISPLAY = 34f
    const val H1 = 28f
    const val H2 = 22f
    const val BODY = 16f
    const val BODY_S = 14f
    const val CAPTION = 12f
    const val TRACK = 0.08f
    const val EYEBROW_TRACK = 0.14f

    // ---- fixed sizes (dp) ------------------------------------------------
    const val NAV_H = 64
    const val NAV_GAP = 12
    const val BTN_H = 56
    const val SEG_H = 40
    const val TILE_W = 96
    const val TILE_H = 104
    const val ART_INSET = 8
    const val GRID_GAP = 16
    const val CHIP = 56
    const val ADD_BTN = 48
    const val ICON = 22
    const val TOUCH = 48
    const val SCROLL_END_PAD = 96

    // ---- motion (ms) -----------------------------------------------------
    const val TAB_MS = 180L
    const val NAV_PILL_MS = 200L
    const val ART_FADE_MS = 220L
    const val SHEET_MS = 260L
    const val PRESS_MS = 120L

    /** How far a tab rises as it fades in, in dp. */
    const val RISE = 8
    const val PRESS_SCALE = 0.97f
    const val KNOB_SCALE = 1.15f
}
