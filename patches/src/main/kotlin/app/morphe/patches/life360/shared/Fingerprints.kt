/*
 * Copyright (C) 2026 a092devs and contributors
 *
 * This file is part of a GPL-3.0 licensed Morphe patch bundle.
 *
 * Built from a clean decompile of com.life360.android.safetymapd 26.48.0
 * (versionCode 2966390).
 *
 * Fingerprints for the Life360 entitlement surface.
 *
 * Design rule
 * -----------
 * A fingerprint may pin a name only if R8 cannot rename it:
 *
 *   * the non-obfuscated `com.life360.*` surface (inapppurchase, model_store,
 *     android.settings.features.internal) — the app reflects on these itself,
 *   * declared return types of those methods,
 *   * platform / framework types.
 *
 * Anything shaped like `u2h`, `iq60`, `ho10`, `i130`, `qwz`, `jwz` is a minified
 * app class that R8 reassigns on every release. Those never appear here as
 * literals: where a signature needs one, the parameter is declared with the `"L"`
 * wildcard, which matches any object type, and the real type is recovered at hook
 * time from the resolved method.
 *
 * That is the whole difference between a patch that survives an app update and one
 * that silently stops applying.
 */

package app.morphe.patches.life360.shared

import app.morphe.patcher.Fingerprint
import com.android.tools.smali.dexlib2.AccessFlags

private const val EEM = "Lcom/life360/inapppurchase/FeatureSetEntitlementManager;"
private const val PREMIUM = "Lcom/life360/inapppurchase/Premium;"
private const val STR = "Ljava/lang/String;"
private const val MAP = "Ljava/util/Map;"

/** `L` = any object type. Used wherever the shipped signature names a minified class. */
private const val ANY_OBJ = "L"

// =========================================================== boolean gates
//
// Every one takes the minified feature enum (`u2h`) as a parameter, so it is
// declared as ANY_OBJ. The method name plus arity is unique on this class.

internal val IsAvailableFingerprint = Fingerprint(
    definingClass = EEM,
    name = "isAvailable",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf(ANY_OBJ, PREMIUM),
)

internal val IsEnabledForAnyCircleFingerprint = Fingerprint(
    definingClass = EEM,
    name = "isEnabledForAnyCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf(ANY_OBJ, PREMIUM),
)

internal val IsEnabledForCircleFingerprint = Fingerprint(
    definingClass = EEM,
    name = "isEnabledForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf(ANY_OBJ, STR, PREMIUM),
)

internal val VictimOnlyCollisionFingerprint = Fingerprint(
    definingClass = EEM,
    name = "isOnVictimOnlyCollisionDispatchAvailable",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf(PREMIUM),
)

internal val VictimOnlySosFingerprint = Fingerprint(
    definingClass = EEM,
    name = "isOnVictimOnlyPremiumSosAvailable",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf(PREMIUM),
)

internal val UserHasPremiumCircleFingerprint = Fingerprint(
    definingClass = EEM,
    name = "userHasPremiumCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf(PREMIUM),
)

/**
 * `CircleFeatures.isPremium(): boolean` — the local Room model used by the circle
 * switcher and map UI. Non-obfuscated package, so this name is safe to pin.
 */
internal val CircleFeaturesIsPremiumFingerprint = Fingerprint(
    definingClass = "Lcom/life360/model_store/base/localstore/CircleFeatures;",
    name = "isPremium",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = emptyList(),
)

/**
 * `CasperFeaturesCore.isFeatureRecognized(String): boolean`
 *
 * The server-flag provider refuses unknown flags. Returning true makes every flag
 * resolve, and `getFlag` then supplies the value.
 */
internal val FeaturesAccessIsEnabledFingerprint = Fingerprint(
    definingClass = "Lcom/life360/android/settings/features/internal/CasperFeaturesCore;",
    name = "isFeatureRecognized",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf(STR),
)

// =========================================================== numeric caps

internal val LocationHistoryFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveLocationHistoryForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "I",
    parameters = listOf(STR, PREMIUM),
)

internal val GpsTrackerFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveGpsTrackerForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "I",
    parameters = listOf(STR, PREMIUM),
)

internal val PlaceAlertsFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolvePlaceAlertsForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "I",
    parameters = listOf(STR, PREMIUM),
)

/** `CasperFeaturesCore.getFlag(String, String): int` — per-circle numeric limit. */
internal val FeaturesAccessGetIntFingerprint = Fingerprint(
    definingClass = "Lcom/life360/android/settings/features/internal/CasperFeaturesCore;",
    name = "getFlag",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "I",
    parameters = listOf(STR, STR),
)

/** `CasperFeaturesCore.getFlag(String): int` — global variant of the same gate. */
internal val FeaturesAccessGetIntForCircleFingerprint = Fingerprint(
    definingClass = "Lcom/life360/android/settings/features/internal/CasperFeaturesCore;",
    name = "getFlag",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "I",
    parameters = listOf(STR),
)

// =========================================================== per-circle objects
//
// Return types here are minified (`ho10`, `i130`, `qwz`, `jwz`), so they are NOT
// pinned. The method name is unique per class, which is enough; the concrete type
// comes from the resolved method at hook time.

internal val IdTheftForCircleFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveIdTheftReimbursementForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR, PREMIUM),
)

internal val StolenPhoneForCircleFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveStolenPhoneReimbursementForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR, PREMIUM),
)

internal val RoadsideForCircleFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveRoadsideAssistanceForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR, PREMIUM),
)

internal val SosDispatchForCircleFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveSosEmergencyDispatchForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR, PREMIUM),
)

internal val TilePackageForCircleFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveTileDevicePackageForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR, PREMIUM),
)

// =========================================================== per-SKU maps
//
// Callers in DefaultMembershipUtil / PremiumCircleUtilImpl cast these results to
// LinkedHashMap explicitly:
//
//     (LinkedHashMap) entitlementManager.resolvePlaceAlertsPerSkus(premium)
//
// so any rewrite MUST return a LinkedHashMap instance, never
// Collections.singletonMap — that is a SingletonMap and throws ClassCastException.

internal val PlaceAlertsPerSkusFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolvePlaceAlertsPerSkus",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = MAP,
    parameters = listOf(PREMIUM),
)

internal val LocationHistoryPerSkusFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveLocationHistoryPerSkus",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = MAP,
    parameters = listOf(PREMIUM),
)

internal val IsAvailableForPerSkusFingerprint = Fingerprint(
    definingClass = EEM,
    name = "isAvailableForPerSkus",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = MAP,
    parameters = listOf(ANY_OBJ, PREMIUM),
)

internal val IdTheftPerSkusFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveIdTheftReimbursementPerSkus",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = MAP,
    parameters = listOf(PREMIUM),
)

internal val StolenPhonePerSkusFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveStolenPhoneReimbursementPerSkus",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = MAP,
    parameters = listOf(PREMIUM),
)

internal val RoadsidePerSkusFingerprint = Fingerprint(
    definingClass = EEM,
    name = "resolveRoadsideAssistancePerSkus",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = MAP,
    parameters = listOf(PREMIUM),
)

internal val TileFulfillmentsFingerprint = Fingerprint(
    definingClass = EEM,
    name = "skuTileClassicFulfillments",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = MAP,
    parameters = listOf(PREMIUM),
)

// =========================================================== billing / UI identity
//
// These drive the "Start 7-day Free Trial" CTA and the price rows. They are the
// visible reason the Membership screen still reads as free.

internal val PremiumPaymentStateForCircleFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/Premium;",
    name = "paymentStateForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR),
)

internal val PremiumSkuForCircleFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/Premium;",
    name = "skuForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR),
)

internal val PremiumTrialForSkuFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/Premium;",
    name = "trialForSku",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR),
)

internal val PremiumPricesForSkuFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/Premium;",
    name = "pricesForSku",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR),
)

internal val PremiumMembershipTierExperienceFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/Premium;",
    name = "membershipTierExperience",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
)

internal val PremiumGetAvailableSkusFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/Premium;",
    name = "getAvailableSkus\$inapppurchase",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Ljava/util/Set;",
    parameters = emptyList(),
)

internal val PremiumAvailableProductsForSkuFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/Premium;",
    name = "availableProductsForSku",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR),
)

internal val PremiumSkuInfoForCircleFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/Premium;",
    name = "skuInfoForCircle",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR),
)

internal val PremiumGetSkuForProductIdFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/Premium;",
    name = "getSkuForProductId",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf(STR),
)

internal val PurchasedSkuInfoPaymentStateFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/PurchasedSkuInfo;",
    name = "getPaymentState",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
)

internal val PurchasedSkuInfoPeriodFingerprint = Fingerprint(
    definingClass = "Lcom/life360/inapppurchase/PurchasedSkuInfo;",
    name = "getPeriod",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = emptyList(),
)
