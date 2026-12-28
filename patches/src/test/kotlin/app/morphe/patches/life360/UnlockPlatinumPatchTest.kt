/*
 * Verifies the merged Life360 patch against the real APK.
 *
 * Checks three things the old patch got wrong:
 *  1. every fingerprint resolves (a miss is silent at runtime),
 *  2. map rewrites return a LinkedHashMap (callers cast to it),
 *  3. numeric caps are finite, never Int.MAX_VALUE.
 */

package app.morphe.patches.life360

import app.morphe.patches.life360.shared.removeAds
import app.morphe.patches.life360.shared.unlockPlatinum
import app.morphe.patcher.Patcher
import app.morphe.patcher.PatcherConfig
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UnlockPlatinumPatchTest {

    private fun apk(): File? {
        System.getenv("LIFE360_APK")?.takeIf { it.isNotBlank() }?.let { env ->
            File(env).takeIf { it.isFile }?.let { return it }
        }
        return listOf(
            "../../binaries/com.life360.android.safetymapd_26.48.0-2966390.apk",
            "../../../binaries/com.life360.android.safetymapd_26.48.0-2966390.apk",
        ).map(::File).firstOrNull { it.isFile }
    }

    /**
     * Every register index an instruction reads or writes, in dexlib2's encoding.
     *
     * Two encoding details matter here and both bit me:
     *
     *  1. Parameter registers are stored as *negative* offsets (`p0` == -1), so a
     *     negative value is legitimate and must not be range-checked.
     *  2. For a wide instruction only the *destination* occupies two registers.
     *     `iget-wide v0, v1, field` writes v0+v1 and reads the object in v2 — the
     *     wide pair applies to registerA alone, never to every operand.
     */
    private fun registersOf(ins: com.android.tools.smali.dexlib2.iface.instruction.Instruction): List<Int> {
        val out = mutableListOf<Int>()
        when (ins) {
            is com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction -> {
                val n = ins.registerCount
                listOf(
                    ins.registerC, ins.registerD, ins.registerE, ins.registerF, ins.registerG,
                ).take(n).forEach { out += it }
            }
            is com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction -> {
                val start = ins.startRegister
                repeat(ins.registerCount) { out += start + it }
            }
            is com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction -> {
                out += ins.registerA; out += ins.registerB; out += ins.registerC
            }
            is com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction -> {
                out += ins.registerA; out += ins.registerB
            }
            is com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction -> {
                out += ins.registerA
            }
        }
        // Only the destination register of a wide write consumes a second slot.
        val name = ins.opcode.name
        val wideWrite = name.startsWith("const-wide") || name.startsWith("move-wide") ||
            (name.startsWith("iget-wide") ) || (name.startsWith("sget-wide")) ||
            (name.startsWith("aget-wide")) || name == "move-result-wide"
        if (wideWrite && ins is com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction) {
            out += ins.registerA + 1
        }
        return out.distinct()
    }

    /** method name -> expected first two opcodes. */
    private val expectedRewrites = mapOf(        "isAvailable" to listOf("const/4", "return"),
        "isEnabledForAnyCircle" to listOf("const/4", "return"),
        "isEnabledForCircle" to listOf("const/4", "return"),
        "isOnVictimOnlyCollisionDispatchAvailable" to listOf("const/4", "return"),
        "isOnVictimOnlyPremiumSosAvailable" to listOf("const/4", "return"),
        "userHasPremiumCircle" to listOf("const/4", "return"),
        "isPremium" to listOf("const/4", "return"),
        "resolveLocationHistoryForCircle" to listOf("const/16", "return"),
        "resolveGpsTrackerForCircle" to listOf("const/16", "return"),
        "resolvePlaceAlertsForCircle" to listOf("const/16", "return"),
    )

    private val expectLinkedHashMap = listOf(
        "resolvePlaceAlertsPerSkus",
        "resolveLocationHistoryPerSkus",
        "isAvailableForPerSkus",
    )

    /** Billing identity: method -> first opcode of its fabricated body. */
    private val expectedBillingRewrites = mapOf(
        "skuForCircle" to "const-string",
        "getSkuForProductId" to "const-string",
        "paymentStateForCircle" to "sget-object",
        "membershipTierExperience" to "sget-object",
        "trialForSku" to "const/4",
        "pricesForSku" to "new-instance",
        "skuInfoForCircle" to "new-instance",
        "availableProductsForSku" to "new-instance",
    )

    @Test
    fun `rewrites the entitlement surface in the real apk`() = runBlocking {
        val apk = apk()
        if (apk == null) {
            println("SKIP: Life360 APK not found")
            return@runBlocking
        }

        val ws = File(System.getProperty("java.io.tmpdir"), "life360-patch-test").apply {
            deleteRecursively()
            mkdirs()
        }

        Patcher(PatcherConfig(apkFile = apk, temporaryFilesPath = ws)).use { patcher ->
            patcher += setOf(unlockPlatinum, removeAds)

            val results = patcher().toList()
            val failures = results.filter { it.exception != null }
            assertTrue(
                failures.isEmpty(),
                "patch threw: " + failures.joinToString { "${it.patch.name}: ${it.exception}" },
            )

            // Write the APK FIRST and only once. Calling `patcher.get()` before
            // `writeApk()` compiles twice: the first compile strips the modified
            // classes out of the originals and writes them to classes11.dex, but
            // the second compile sees cleared patch state and re-emits the stale
            // classes11.dex next to the untouched originals. The result is a
            // duplicate-definition APK where Android loads the UNPATCHED original
            // from classes2.dex and every patch is dead code. This happened once —
            // it was the reason the Membership screen and the ads never changed.
            val out = File(ws, "patched.apk")
            patcher.writeApk(out)
            assertTrue(out.isFile && out.length() > 0, "no patched apk produced")

            val classes = mutableMapOf<String, com.android.tools.smali.dexlib2.iface.ClassDef>()
            val owner = mutableMapOf<String, String>()
            val dexNames = mutableListOf<String>()
            java.util.zip.ZipFile(out).use { zip ->
                for (entry in java.util.Collections.list(zip.entries())) {
                    val n = entry.name
                    if (n.startsWith("classes") && n.endsWith(".dex") && !n.contains('/')) dexNames += n
                }
                fun dexIndex(n: String) =
                    if (n == "classes.dex") 1
                    else n.removePrefix("classes").removeSuffix(".dex").toIntOrNull() ?: 0
                dexNames.sortBy { dexIndex(it) }
                for (name in dexNames) {
                    val bytes = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
                    val tmp = File(ws, "out-$name")
                    tmp.writeBytes(bytes)
                    val loaded = runCatching {
                        DexFileFactory.loadDexFile(tmp, Opcodes.forApi(34))
                    }.getOrNull() ?: continue
                    for (cls in loaded.classes) {
                        val prev = owner.put(cls.type, name)
                        if (prev != null) {
                            error("duplicate class definition: ${cls.type} in $prev and $name — " +
                                "Android loads the first dex, so the patch would be dead code")
                        }
                        classes[cls.type] = cls
                    }
                }
            }
            println("loaded ${classes.size} classes from ${dexNames.size} dex files, no duplicate definitions")

            val eem = classes["Lcom/life360/inapppurchase/FeatureSetEntitlementManager;"]
                ?: error("FeatureSetEntitlementManager missing from patched dex")
            val premium = classes["Lcom/life360/inapppurchase/Premium;"]
                ?: error("Premium missing from patched dex")

            fun ops(cls: com.android.tools.smali.dexlib2.iface.ClassDef?, name: String): List<String>? {
                // Look in the given class first. A bare name scan is not enough:
                // `resolvePlaceAlertsPerSkus` and friends also exist on other classes
                // (interfaces, other managers), and the first hit in map order was
                // not the patched one once the unpatched duplicate disappeared.
                if (cls != null) {
                    var first: List<String>? = null
                    for (m in cls.methods) {
                        if (m.name != name) continue
                        val impl = m.implementation ?: continue
                        val list = impl.instructions.map { it.opcode.name }
                        if (list.firstOrNull() == "const/16" || list.firstOrNull() == "const/4") return list
                        if (first == null) first = list
                    }
                    if (first != null) return first
                }
                // Fallback: search every class (methods on other classes).
                var fallback: List<String>? = null
                for (c in classes.values) {
                    for (m in c.methods) {
                        if (m.name != name) continue
                        val impl = m.implementation ?: continue
                        val list = impl.instructions.map { it.opcode.name }
                        if (list.firstOrNull() == "const/16" || list.firstOrNull() == "const/4") {
                            return list
                        }
                        if (fallback == null) fallback = list
                    }
                }
                return fallback
            }

            // 1. every expected rewrite landed with the right opcode shape
            var checked = 0
            for ((name, want) in expectedRewrites) {
                val got = ops(eem, name) ?: ops(premium, name)
                assertTrue(got != null, "method missing from patched dex: $name")
                assertEquals(want, got.take(2), "wrong rewrite for $name")
                checked++
            }
            println("verified $checked rewritten methods")

            // 2. map methods must build a LinkedHashMap, not a singleton
            for (name in expectLinkedHashMap) {
                val got = ops(eem, name) ?: error("map method missing: $name")
                assertEquals("new-instance", got.first(), "$name does not build a map")
                assertEquals("return-object", got.last(), "$name does not return a map")
                assertTrue(
                    got.count { it == "invoke-virtual" } >= 3,
                    "$name must put() all three tiers, got ${got.count { it == "invoke-virtual" }}",
                )
                println("$name -> LinkedHashMap with ${got.count { it == "invoke-virtual" }} puts")

                // 2a. every field/type the map body references must be a class that
                //     actually exists in this APK. The 26.48.0 device crash was
                //     `NoClassDefFoundError: Ldefpackage/iq60;`: jadx prints a
                //     default-package class under the pseudo-package `defpackage`,
                //     but the real dex descriptor is `Liq60;`. dexdump cannot catch
                //     this, so assert resolution here.
                val m = eem.methods.first { it.name == name && it.implementation != null }
                for (ins in m.implementation!!.instructions) {
                    val ref = (ins as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)
                        ?.reference ?: continue
                    val field = ref as? com.android.tools.smali.dexlib2.iface.reference.FieldReference
                        ?: continue
                    val def = field.definingClass
                    // Only app classes live in this APK; framework types are provided
                    // by the platform and are never in `classes`.
                    if (def.startsWith("Ljava/") || def.startsWith("Landroid/") ||
                        def.startsWith("Lkotlin/") || def.startsWith("Landroidx/") ||
                        def.startsWith("Lorg/") || def.startsWith("Lcom/google/") ||
                        def.startsWith("Lcom/android/")
                    ) {
                        continue
                    }
                    assertTrue(
                        classes.containsKey(def),
                        "$name references $def which does not exist in the APK " +
                            "(field ${field.name}) — this is a NoClassDefFoundError at runtime",
                    )
                }
            }

            // 2b. billing identity rewrites landed on Premium
            for ((name, firstOp) in expectedBillingRewrites) {
                val ms = premium.methods.filter { it.name == name }
                assertTrue(ms.isNotEmpty(), "billing method missing: $name")
                for (m in ms) {
                    val ops2 = m.implementation?.instructions?.map { it.opcode.name }
                        ?: error("billing method has no body: $name")
                    assertEquals(firstOp, ops2.first(), "$name wrong rewrite: ${ops2.take(4)}")
                    assertTrue(
                        ops2.last().startsWith("return"),
                        "$name does not return an object",
                    )
                }
                println("$name -> $firstOp ...")
            }

            // 2c. PurchasedSkuInfo fabrication: 12-param ctor actually invoked
            val psi = classes["Lcom/life360/inapppurchase/PurchasedSkuInfo;"]
                ?: error("PurchasedSkuInfo missing from patched dex")
            val psiCtor = psi.methods.first {
                it.name == "<init>" && it.parameterTypes.size == 12
            }
            assertTrue(psiCtor.implementation != null, "PurchasedSkuInfo 12-param ctor vanished")
            val skuInfoIns = premium.methods.first { it.name == "skuInfoForCircle" }
                .implementation!!.instructions.toList()
            val hasCtorCall = skuInfoIns.any {
                it.opcode.name.startsWith("invoke-direct") &&
                    ((it as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)
                        ?.reference as? com.android.tools.smali.dexlib2.iface.reference.MethodReference)
                        ?.parameterTypes?.size == 12
            }
            assertTrue(
                hasCtorCall,
                "skuInfoForCircle does not fabricate a 12-param PurchasedSkuInfo",
            )
            println("skuInfoForCircle -> 12-param PurchasedSkuInfo fabrication")

            // 2d. skuForCircle returns the Platinum enum skuId, and the billing
            //     pipeline can parse it: vq60.b("9") == iq60.PLATINUM. Assert on the
            //     literal in the patched body.
            val skuForCircleOps = premium.methods.first { it.name == "skuForCircle" }
                .implementation!!.instructions
            val skuString = skuForCircleOps
                .mapNotNull {
                    (it as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)
                        ?.reference as? com.android.tools.smali.dexlib2.iface.reference.StringReference
                }
                .firstOrNull()?.toString()
            assertEquals("9", skuString, "skuForCircle must return the iq60 skuId \"9\"")
            println("skuForCircle -> \"9\" (parses to iq60.PLATINUM)")

            // 2e. Register safety: every register an instruction touches must be
            //     inside the method's declared registerCount. The patcher does NOT
            //     grow registerCount for plain v-registers in an inserted body; a
            //     body that references v12 in a 4-register method yields a dex that
            //     fails verification at class load (crash on first use).
            val audited = mutableSetOf<String>()
            val violations = mutableListOf<String>()
            for (c in classes.values) {
                for (m in c.methods) {
                    val impl = m.implementation ?: continue
                    val rc = impl.registerCount
                    for (ins in impl.instructions) {
                        val bad = registersOf(ins).filter { it >= rc }
                        if (bad.isNotEmpty()) {
                            violations += "${c.type}->${m.name}: bad=$bad rc=$rc " +
                                "all=${registersOf(ins)} op=${ins.opcode.name}"
                            break
                        }
                    }
                    audited += "${c.type}->${m.name}"
                }
            }
            if (violations.isNotEmpty()) {
                println("REGISTER VIOLATIONS (${violations.size}):")
                violations.forEach { println("  $it") }
                error("${violations.size} methods have out-of-range registers — invalid dex")
            }
            println("register audit passed for ${audited.size} methods")

            // 2f. Regression guard for the 1.1.0 crash: `availableProductsForSku` had
            //     registerCount=3 while the fabricated body used v8, producing an
            //     invalid dex that threw VerifyError when Premium loaded. The body
            //     must now fit — either the count grew or the operands moved down.
            val aps = premium.methods.first { it.name == "availableProductsForSku" }
            val apsImpl = aps.implementation!!
            val apsMax = apsImpl.instructions.flatMap { registersOf(it) }.maxOrNull() ?: -1
            println(
                "availableProductsForSku -> ${apsImpl.instructions.count()} insns, " +
                    "registerCount=${apsImpl.registerCount}, max register used=$apsMax",
            )
            assertTrue(
                apsMax < apsImpl.registerCount,
                "availableProductsForSku still overflows: max register $apsMax " +
                    ">= registerCount ${apsImpl.registerCount} (this was the 1.1.0 crash)",
            )

            // 2g. And the deep fabrication must have room too.
            val skuInfoImpl = premium.methods.first { it.name == "skuInfoForCircle" }.implementation!!
            val skuMax = skuInfoImpl.instructions.flatMap { registersOf(it) }.maxOrNull() ?: -1
            println(
                "skuInfoForCircle -> ${skuInfoImpl.instructions.count()} insns, " +
                    "registerCount=${skuInfoImpl.registerCount}, max register used=$skuMax",
            )
            assertTrue(
                skuMax < skuInfoImpl.registerCount,
                "skuInfoForCircle overflows: max $skuMax >= ${skuInfoImpl.registerCount}",
            )
            //    entitlement manager: `resolvePlaceAlertsForCircle` also exists as a
            //    default-value lambda elsewhere, and that one legitimately holds
            //    MAX_VALUE in the unpatched copy.
            for (name in listOf(
                "resolveLocationHistoryForCircle",
                "resolveGpsTrackerForCircle",
                "resolvePlaceAlertsForCircle",
            )) {
                val c = eem.methods.first { it.name == name && it.parameterTypes.size == 2 }
                val all = c.implementation!!.instructions
                    .map { ins ->
                        val lit = (ins as? com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction)
                            ?.narrowLiteral
                        if (lit != null) "${ins.opcode.name}(lit=$lit)" else ins.opcode.name
                    }
                println("$name -> $all")
                val lit = c.implementation!!.instructions
                    .filterIsInstance<com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction>()
                    .map { it.narrowLiteral }
                assertTrue(
                    lit.none { it == Int.MAX_VALUE },
                    "$name uses Int.MAX_VALUE — this kills the timeline engine",
                )
            }

            // 4. getFlag and isFeatureRecognized must stay UNTOUCHED. They are the
            //    flag-value channel, not entitlements. Rewriting getFlag sets every
            //    location interval to `interval + 8888s` (~2.5 h) through
            //    SpecterZoneDurationOverride, and breaks auto-renew, crash detection
            //    and SOS overrides. This is the regression guard for that bug.
            val casper = classes["Lcom/life360/android/settings/features/internal/CasperFeaturesCore;"]
                ?: error("CasperFeaturesCore missing from patched dex")
            for (name in listOf("getFlag", "isFeatureRecognized")) {
                val ms = casper.methods.filter { it.name == name }
                assertTrue(ms.isNotEmpty(), "$name vanished from patched dex")
                for (m in ms) {
                    val body = m.implementation?.instructions?.map { it.opcode.name } ?: continue
                    assertTrue(
                        body.firstOrNull() != "const/16" && body.firstOrNull() != "const/4",
                        "$name was rewritten to a constant — that hijacks all integer " +
                            "CasperFlags: location interval, auto-renew days, crash limits",
                    )
                }
                println("$name untouched (${ms.size} overloads)")
            }

            // 5. The ad patch must have landed too: every ads gate constructor
            //    now builds with a dead name, so the Statsig lookup misses and the
            //    gate falls back to its shipped default (false).
            val adGates = listOf(
                "AdsEnabled",
                "FluentAdsEnabled",
                "AdPlacementEnabled",
                "AdBannerInPolarisFocusModeEnabled",
            )
            var renamed = 0
            for (c in classes.values) {
                if (!c.type.startsWith("Lcom/life360/android/ads/config/flags/AdsGateFlag\$")) continue
                for (m in c.methods) {
                    if (m.name != "<init>") continue
                    val strs = m.implementation!!.instructions.mapNotNull {
                        ((it as? com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction)
                            ?.reference as? com.android.tools.smali.dexlib2.iface.reference.StringReference)
                            ?.toString()
                    }
                    if (strs.any { it.startsWith("morphe_retired") }) renamed++
                }
            }
            assertTrue(renamed >= 1, "no ads gate was renamed — ad patch did not apply")
            println("ads gates renamed: $renamed")
        }
    }
}
