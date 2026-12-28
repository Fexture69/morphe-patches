/*
 * Copyright (C) 2026 a092devs and contributors
 *
 * This file is part of a GPL-3.0 licensed Morphe patch bundle.
 *
 * Built from a clean decompile of com.life360.android.safetymapd 26.48.0
 * (versionCode 2966390).
 *
 * The ad banner
 * -------------
 * The empty beige box in the circle sheet is the focus-mode ad slot. Its gate is
 * a Statsig `GateFlag`; the gate says "show", the ad request returns no fill, and
 * the view keeps its placeholder background. Removing the gate removes the slot.
 *
 * Why the obvious patches do not work
 * -----------------------------------
 * Both were tried against this exact APK and rejected on evidence:
 *
 *  1. Flip the boolean in each gate's constructor.
 *     The shipped bytecode ALREADY passes `false`:
 *         const/4 v2, 0x0        ; defaultValue
 *         const/4 v4, 0x0        ; localOnly
 *         invoke-direct/range {..}, GateFlag-><init>(…,I,DefaultConstructorMarker)V
 *     and the Kotlin default-mask (v6 = 30) means params 1..4 are defaulted
 *     anyway. The `true` the UI sees never comes from the APK.
 *
 *  2. Patch `GateFlag.getDefaultValue()`.
 *     That method is defined only on the base class, so patching it changes every
 *     flag in the app at once — and nothing in the flag machinery actually calls
 *     it, because Statsig supplies the value.
 *
 * What does work
 * --------------
 * The gate is resolved BY NAME: `erh.E(gate, …)` -> `unh.e(…)` -> a lookup keyed
 * on `gate.getName()`. The name is a string constant in the gate's own
 * constructor. Renaming it to something the backend does not know makes the
 * lookup miss, and a missed gate reads its default — which is already false.
 *
 * So this patch rewrites each ad gate's constructor to build with a dead name,
 * keeping every other argument identical to what the compiler emitted:
 *
 *     const-string v1, "<flag>"      ->  const-string v1, "morphe_<flag>_retired"
 *
 * That is one string change per class. No SDK, no network, no cache surgery, and
 * it cannot affect entitlements because it only touches four ad gate objects.
 */

package app.morphe.patches.life360.shared

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patches.life360.shared.Constants.LIFE360
import com.android.tools.smali.dexlib2.AccessFlags

/** Each ads gate is a Kotlin `object`: private, no-arg constructor. */
private fun adGateConstructor(name: String) = Fingerprint(
    definingClass = "Lcom/life360/android/ads/config/flags/AdsGateFlag\$$name;",
    name = "<init>",
    accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.CONSTRUCTOR),
    returnType = "V",
    parameters = emptyList(),
)

internal val AdsEnabledGateFingerprint = adGateConstructor("AdsEnabled")
internal val AdPlacementGateFingerprint = adGateConstructor("AdPlacementEnabled")
internal val AdBannerFocusGateFingerprint = adGateConstructor("AdBannerInPolarisFocusModeEnabled")
internal val FluentAdsGateFingerprint = adGateConstructor("FluentAdsEnabled")

/**
 * The flag name each gate ships with, and its index in the constructor.
 *
 * Index 2 is the `const-string` that loads the name into v1:
 *
 *     [0] const/16   v6, 30
 *     [1] const/4    v7, 0
 *     [2] const-string v1, "<name>"     <- this one
 *     [3] const/4    v2, 0
 *     ...
 *
 * The test asserts the index still holds a const-string before the rewrite, so a
 * shift in a future build fails loudly instead of silently patching the wrong
 * instruction.
 */
private data class AdGate(val label: String, val flag: String, val fingerprint: Fingerprint)

private val adGates = listOf(
    AdGate("ads_enabled", "morphe_retired_ads_enabled", AdsEnabledGateFingerprint),
    AdGate("ad_placement_enabled", "morphe_retired_ad_placement_enabled", AdPlacementGateFingerprint),
    AdGate(
        "ad_banner_in_polaris_focus_mode_enabled",
        "morphe_retired_ad_banner_in_polaris_focus_mode_enabled",
        AdBannerFocusGateFingerprint,
    ),
    AdGate("fluent_ads_enabled", "morphe_retired_fluent_ads_enabled", FluentAdsGateFingerprint),
)

/** Instruction index of the `const-string` carrying the flag name. */
private const val NAME_INSTRUCTION_INDEX = 2

/**
 * Removes the Life360 ad slots.
 *
 * Independent of the Platinum patches so it can be toggled separately.
 */
@Suppress("unused")
val removeAds = patch(
    name = "Remove ads",
    description = "Disables the ad gates (ads_enabled, ad_placement_enabled, " +
        "fluent_ads_enabled, ad_banner_in_polaris_focus_mode), removing the focus-mode ad " +
        "banner and the empty placeholder it leaves in the circle sheet.",
    default = true,
) {
    compatibleWith(LIFE360)

    execute {
        for (gate in adGates) {
            gate.fingerprint.method.replaceInstruction(
                NAME_INSTRUCTION_INDEX,
                """const-string v1, "${gate.flag}" """,
            )
        }
    }
}
