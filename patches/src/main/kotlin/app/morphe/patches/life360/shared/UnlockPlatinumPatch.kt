/*
 * Copyright (C) 2026 a092devs and contributors
 *
 * This file is part of a GPL-3.0 licensed Morphe patch bundle.
 *
 * Built from a clean decompile of com.life360.android.safetymapd 26.48.0
 * (versionCode 2966390).
 *
 * Unlock Platinum
 * ---------------
 * Life360 gates every paid feature behind `FeatureSetEntitlementManager`, plus a
 * billing identity layer on `Premium` that drives the upsell UI. Rewriting only
 * the booleans leaves the Membership screen showing "Start 7-day Free Trial" and
 * a price list, because that screen reads per-SKU maps and `Premium` fields
 * directly.
 *
 * This patch rewrites the whole decision surface:
 *
 *   * boolean gates  -> true
 *   * numeric caps   -> small finite limits (NOT Int.MAX_VALUE)
 *   * per-SKU maps   -> LinkedHashMap keyed by tier
 *
 * Three rules are load-bearing, each learned from a real failure:
 *
 *  1. The body must be CLEARED before writing. `replaceInstructions(0, …)` only
 *     inserts; the original instructions stay behind the new `return` as dead code.
 *     That is invisible in a decompiler (it stops at the return) but it leaves the
 *     old `sput`/`const` values in the dex, and a later reader — including the
 *     verifier and anyone auditing the patch — sees them.
 *
 *  2. Map methods MUST return a `LinkedHashMap`. Callers cast:
 *         (LinkedHashMap) entitlementManager.resolvePlaceAlertsPerSkus(premium)
 *     Returning `Collections.singletonMap` is a SingletonMap and throws
 *     ClassCastException inside the Membership view.
 *
 *  3. Numeric caps MUST be small and finite. `resolveLocationHistoryForCircle`
 *     feeds a state-flow combine that walks every day; Int.MAX_VALUE makes that
 *     loop allocate until the Dalvik heap dies.
 */

package app.morphe.patches.life360.shared

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstructions
import app.morphe.patcher.patch.patch
import app.morphe.patches.life360.shared.Constants.LIFE360

/** Location-history days. Gold-tier value; small and finite by design. */
private const val HISTORY_DAYS = 30

/** GPS tracker cap. 99 matches the upstream Morphe source this port descends from. */
private const val GPS_TRACKERS = 99

/** Place-alert quota, capped at a large finite number rather than Unlimited. */
private const val PLACE_ALERTS = 8888

private const val SKU = "Liq60;"
private const val LINKED_HASH_MAP = "Ljava/util/LinkedHashMap;"
private const val INTEGER = "Ljava/lang/Integer;"
private const val BOOLEAN = "Ljava/lang/Boolean;"
private const val TD3 = "Ltd3;"

/**
 * Platinum's enum skuId (`iq60.PLATINUM.skuId`), the space the billing pipeline
 * parses with `vq60.b` and compares against `Membership.tripleTierSkuIds`.
 * Deliberately NOT `kq4.VALUE_PLATINUM` ("platinum") — that is the display-name
 * space produced by `vq60.a`, never parsed back.
 */
private const val SKU_ID_PLATINUM = "9"

/** The upsell tiers the Membership matrix renders. Loaded BY NAME, never by ordinal. */
private val TIERS = listOf("SILVER", "GOLD", "PLATINUM")

/**
 * Replace a method body outright.
 *
 * `clearBody()` does not exist in patcher 2.9.2, so the body is removed with
 * `removeInstructions(method, 0, instructionCount)` first. Without this the old
 * instructions survive behind the new `return`.
 */
private fun app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.replaceBody(smali: String) {
    val count = implementation?.instructions?.count() ?: 0
    if (count > 0) removeInstructions(0, count)
    addInstructions(0, smali.trimIndent())
}

/**
 * Registers here are TEMPORARY (`t0`, `t1`, …), not plain `v` registers.
 *
 * This is load-bearing. The patcher only grows a method's register count when the
 * inserted smali uses temporary registers: `TemporaryRegisters.prepare` plans an
 * allocation, calls `addRegistersBeforeParameters` when imports don't fit, and
 * rewrites formats/range calls as needed. With plain `v` registers it takes the
 * numbers at face value and only *checks* them against the existing register
 * count — so a body written with `v8` in a 3-register method produces a dex that
 * fails verification at class load, which is an immediate app crash.
 *
 * That bug shipped in 1.1.0 (`availableProductsForSku` wrote `v8` into a
 * 3-register method). The register audit in the patch test now catches it.
 */
private fun putBoxedInt(value: Int): String = buildString {
    for (tier in TIERS) {
        appendLine("    sget-object t1, $SKU->$tier:$SKU")
        appendLine("    const/16 t2, $value")
        appendLine("    invoke-static {t2}, $INTEGER->valueOf(I)$INTEGER")
        appendLine("    move-result-object t2")
        appendLine(
            "    invoke-virtual {t0, t1, t2}, " +
                "$LINKED_HASH_MAP->put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
        )
        appendLine("    move-result-object t3")
    }
}

private fun putBoxedBool(): String = buildString {
    for (tier in TIERS) {
        appendLine("    sget-object t1, $SKU->$tier:$SKU")
        appendLine("    sget-object t2, $BOOLEAN->TRUE:$BOOLEAN")
        appendLine(
            "    invoke-virtual {t0, t1, t2}, " +
                "$LINKED_HASH_MAP->put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
        )
        appendLine("    move-result-object t3")
    }
}

/** Place-alert values are `ud3`; `td3.a` is the "Unlimited" singleton. */
private fun putTd3(): String = buildString {
    for (tier in TIERS) {
        appendLine("    sget-object t1, $SKU->$tier:$SKU")
        appendLine("    sget-object t2, $TD3->a:$TD3")
        appendLine(
            "    invoke-virtual {t0, t1, t2}, " +
                "$LINKED_HASH_MAP->put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
        )
        appendLine("    move-result-object t3")
    }
}

private fun mapOf(body: String): String = """
    new-instance t0, $LINKED_HASH_MAP
    invoke-direct {t0}, $LINKED_HASH_MAP-><init>()V
${body.trimEnd()}
    return-object t0
"""

@Suppress("unused")
val unlockPlatinum = patch(
    name = "Unlock Platinum",
    description = "Unlocks Life360 Platinum end to end: entitlement gates, per-circle caps and the " +
        "per-SKU maps the Membership comparison matrix renders. Server-validated data still reads " +
        "as free.",
    default = true,
) {
    compatibleWith(LIFE360)

    execute {
        // ------------------------------------------------------ boolean gates
        for (fingerprint in listOf<Fingerprint>(
            IsAvailableFingerprint,
            IsEnabledForAnyCircleFingerprint,
            IsEnabledForCircleFingerprint,
            VictimOnlyCollisionFingerprint,
            VictimOnlySosFingerprint,
            UserHasPremiumCircleFingerprint,
            CircleFeaturesIsPremiumFingerprint,
        )) {
            fingerprint.method.replaceBody(
                """
                    const/4 t0, 0x1
                    return t0
                """,
            )
        }

        // ------------------------------------------------------ per-circle caps
        //
        // History is the one that matters: the timeline engine walks it.
        LocationHistoryFingerprint.method.replaceBody(
            """
                const/16 t0, $HISTORY_DAYS
                return t0
            """,
        )
        GpsTrackerFingerprint.method.replaceBody(
            """
                const/16 t0, $GPS_TRACKERS
                return t0
            """,
        )
        PlaceAlertsFingerprint.method.replaceBody(
            """
                const/16 t0, $PLACE_ALERTS
                return t0
            """,
        )

        // ------------------------------------------------------ deliberately not patched
        //
        // `CasperFeaturesCore.getFlag` looks like an entitlement gate and is not. It
        // is the single value channel for all 28 `CasperFlag` integer flags, and no
        // entitlement code calls it — `FeatureSetEntitlementManager` has zero
        // references to CasperFeaturesCore. The real consumers are duration and limit
        // overrides, for example:
        //
        //     CasperFlag.SpecterZoneDurationOverride -> u140.A(interval, fallback):
        //         flag > 0 ? SECONDS.toMillis(flag) + interval : interval + fallback
        //
        // Returning a large constant there unlocks nothing and rewrites every
        // location interval to `interval + 8888s` (~2.5 hours), plus 8888-day
        // auto-renew reminders, crash-detection limits and SOS overrides. Upstream
        // ships exactly that hazard by returning Int.MAX_VALUE.
        //
        // `isFeatureRecognized` is left alone too: it only decides whether the flag
        // registry throws FlagValueNotFoundException, so forcing it true makes
        // unknown flags resolve to 0 instead of erroring, and unlocks nothing.
        //
        // Numeric entitlements are already served by the three per-circle methods
        // above, which the entitlement manager does consume.

        // ------------------------------------------------------ per-SKU maps
        // LinkedHashMap, not singletonMap: callers cast to LinkedHashMap. All three
        // tiers are keyed so the matrix renders a full column per tier.
        PlaceAlertsPerSkusFingerprint.method.replaceBody(mapOf(putTd3()))
        LocationHistoryPerSkusFingerprint.method.replaceBody(mapOf(putBoxedInt(HISTORY_DAYS)))
        IsAvailableForPerSkusFingerprint.method.replaceBody(mapOf(putBoxedBool()))

        // ------------------------------------------------------ billing identity
        //
        // The `Premium` billing entity drives the Membership screen: payment badge,
        // sku labels, "next upgrade" targeting and the trial CTA. For a free
        // account every read is empty, so the screen shows the upsell. The whole
        // pipeline keys off the enum skuId space ("7"/"8"/"9" = SILVER/GOLD/
        // PLATINUM, `vq60.b` parses them back to `iq60`), so returning "9" makes
        // every consumer — active-sku flows, isActiveCircleFree,
        // getActiveMappedSkuOrFree, tier experience — read Platinum on its own.
        // No $lambda$0 methods are touched: they are private, version-fragile, and
        // derive naturally once the accessors below return Platinum values.
        //
        // The patcher's smali compiler grows register counts and fits formats on
        // its own, so the fabrication bodies can use plain v0..v12 registers.
        PremiumSkuForCircleFingerprint.method.replaceBody(
            """
                const-string t0, "$SKU_ID_PLATINUM"
                return-object t0
            """,
        )
        PremiumGetSkuForProductIdFingerprint.method.replaceBody(
            """
                const-string t0, "$SKU_ID_PLATINUM"
                return-object t0
            """,
        )
        PremiumPaymentStateForCircleFingerprint.method.replaceBody(
            """
                sget-object t0, Lcom/life360/inapppurchase/PaymentState;->PAID:Lcom/life360/inapppurchase/PaymentState;
                return-object t0
            """,
        )
        PremiumMembershipTierExperienceFingerprint.method.replaceBody(
            """
                sget-object t0, Lcom/life360/inapppurchase/MembershipTierExperience;->TRIPLE_TIER:Lcom/life360/inapppurchase/MembershipTierExperience;
                return-object t0
            """,
        )
        PremiumTrialForSkuFingerprint.method.replaceBody(
            """
                const/4 t0, 0x7
                invoke-static {t0}, $INTEGER->valueOf(I)$INTEGER
                move-result-object t0
                return-object t0
            """,
        )
        PremiumPricesForSkuFingerprint.method.replaceBody(
            """
                new-instance t0, Lcom/life360/inapppurchase/Prices;
                const-wide t1, 0x4033fe147ae147aeL
                const-wide t3, 0x4048fe147ae147aeL
                const-string t5, "${'$'}19.99/mo"
                const-string t6, "${'$'}49.99/yr"
                const-string t7, "USD"
                invoke-direct/range {t0 .. t7}, Lcom/life360/inapppurchase/Prices;-><init>(DDLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V
                return-object t0
            """,
        )

        // A full 12-param PurchasedSkuInfo: Platinum annual, paid, trial converted,
        // purchase time 2025-07-09, next billing 2030-01-01. ownerId passes through
        // p1 (the circle's own subscription owner id).
        PremiumSkuInfoForCircleFingerprint.method.replaceBody(
            """
                new-instance t0, Lcom/life360/inapppurchase/PurchasedSkuInfo;
                const-string t1, "$SKU_ID_PLATINUM"
                const-string t2, "premium_4999_yearly_1"
                const-string t3, "google_play"
                sget-object t4, Lcom/life360/model_store/base/localstore/room/premium/PurchasePeriod;->ANNUAL:Lcom/life360/model_store/base/localstore/room/premium/PurchasePeriod;
                move-object/from16 t5, p1
                const-string t6, "1752019200"
                const-string t7, "1893456000"
                sget-object t8, Lcom/life360/inapppurchase/PaymentState;->PAID:Lcom/life360/inapppurchase/PaymentState;
                sget-object t9, Lcom/life360/inapppurchase/TrialState;->CONVERTED:Lcom/life360/inapppurchase/TrialState;
                const/4 t10, 0x0
                const/4 t11, 0x0
                const/4 t12, 0x0
                invoke-direct/range {t0 .. t12}, Lcom/life360/inapppurchase/PurchasedSkuInfo;-><init>(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Lcom/life360/model_store/base/localstore/room/premium/PurchasePeriod;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Lcom/life360/inapppurchase/PaymentState;Lcom/life360/inapppurchase/TrialState;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V
                return-object t0
            """,
        )

        // Class-level backstop: any PurchasedSkuInfo that reached the local store
        // before patching also reads as paid annual.
        PurchasedSkuInfoPaymentStateFingerprint.method.replaceBody(
            """
                sget-object t0, Lcom/life360/inapppurchase/PaymentState;->PAID:Lcom/life360/inapppurchase/PaymentState;
                return-object t0
            """,
        )
        PurchasedSkuInfoPeriodFingerprint.method.replaceBody(
            """
                sget-object t0, Lcom/life360/model_store/base/localstore/room/premium/PurchasePeriod;->ANNUAL:Lcom/life360/model_store/base/localstore/room/premium/PurchasePeriod;
                return-object t0
            """,
        )

        // availableProductsForSku feeds isTrialAvailable() and checkout product
        // lookup; every list carries one plausible Google Play product id.
        PremiumAvailableProductsForSkuFingerprint.method.replaceBody(
            """
                new-instance t0, Lcom/life360/inapppurchase/AvailableProductIds;
                const-string t1, "premium_4999_monthly_1"
                invoke-static {t1}, Ljava/util/Collections;->singletonList(Ljava/lang/Object;)Ljava/util/List;
                move-result-object t1
                const-string t2, "premium_4999_yearly_1"
                invoke-static {t2}, Ljava/util/Collections;->singletonList(Ljava/lang/Object;)Ljava/util/List;
                move-result-object t2
                const/4 t3, 0x1
                const/4 t4, 0x1
                move-object t5, t1
                move-object t6, t2
                const/4 t7, 0x0
                invoke-static {t7}, $INTEGER->valueOf(I)$INTEGER
                move-result-object t7
                const/4 t8, 0x0
                invoke-static {t8}, $INTEGER->valueOf(I)$INTEGER
                move-result-object t8
                invoke-direct/range {t0 .. t8}, Lcom/life360/inapppurchase/AvailableProductIds;-><init>(Ljava/util/List;Ljava/util/List;ZZLjava/util/List;Ljava/util/List;Ljava/lang/Integer;Ljava/lang/Integer;)V
                return-object t0
            """,
        )

        // The tier set the upsell UI may offer. Keyed in enum skuId space so the
        // `iq60` comparison in membershipTierExperience's consumers still holds.
        PremiumGetAvailableSkusFingerprint.method.replaceBody(
            """
                new-instance t0, Ljava/util/LinkedHashSet;
                invoke-direct {t0}, Ljava/util/LinkedHashSet;-><init>()V
                const-string t1, "$SKU_ID_PLATINUM"
                invoke-interface {t0, t1}, Ljava/util/Set;->add(Ljava/lang/Object;)Z
                return-object t0
            """,
        )
    }
}
