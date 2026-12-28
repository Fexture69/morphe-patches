/*
 * Copyright (C) 2026 a092devs and contributors
 *
 * This file is part of a GPL-3.0 licensed Morphe patch bundle.
 * Ported to the Morphe static-rewrite model from the NexFusion
 * runtime-hook patch of the same name.
 */

package app.morphe.patches.life360.shared

import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

/**
 * Compatibility metadata for Life360.
 *
 * Only versions this bundle was actually developed against are listed. A
 * `version = null` target is deliberately NOT declared: every rewrite below pins a
 * method by its stable `com.life360.inapppurchase` surface, but the *constant*
 * values the app assigns to its entitlement enums are version-specific. Claiming
 * "all future versions" would ship silent breakage.
 */
object Constants {
    val LIFE360 = Compatibility(
        name = "Life360",
        packageName = "com.life360.android.safetymapd",
        appIconColor = 0x1A73E8,
        targets = listOf(
            // Verified against this build (versionCode 2966390).
            AppTarget(version = "26.48.0"),
        ),
    )
}
