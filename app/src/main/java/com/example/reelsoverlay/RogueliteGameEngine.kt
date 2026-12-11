package com.example.reelsoverlay

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.random.Random

class RogueliteGameEngine {

    enum class Phase {
        PLAYING,
        ALLY_OFFER,
        SHOP,
        VICTORY,
        GAME_OVER
    }

    enum class CardCategory {
        CHIP, SAVE, ITEM, METAVERSE, PACK
    }

    data class ChipInstance(
        val uid: String,
        val id: String,
        val name: String,
        val isVirus: Boolean = false,
        var upgrades: Int = 0,
        var customWord: String = "",
        var cleanStreak: Int = 0
    ) {
        fun baseValue(): Double {
            val v = 1.0 + (upgrades * 2.0)
            return if (isVirus) -v else v
        }
    }

    data class SaveInstance(
        val uid: String,
        val id: String,
        val name: String,
        var numericParam: Double = 0.0
    )

    data class ItemInstance(
        val uid: String,
        val id: String,
        val name: String,
        var numericParam: Double = 0.0
    )

    data class MetaverseDef(
        val id: String,
        val name: String
    )

    data class AllyInstance(
        val creator: String,
        val archetypeId: String,
        val archetypeName: String
    )

    data class ShopOffer(
        val offerId: String,
        val category: CardCategory,
        val refId: String,
        val name: String,
        val baseCost: Long,
        var sold: Boolean = false
    )

    data class AdminDef(
        val id: String,
        val name: String,
        val modifierTag: String
    )

    var phase: Phase = Phase.PLAYING
    var round: Int = 1
    var roundSauce: Long = 0L
    var roundTargetMultiplier: Long = 1L
    var bankSauce: Long = 0L
    var reelsRemaining: Int = 20
    var baseReelsPerRound: Int = 20
    var reelsScrolledTotal: Int = 0
    var itemsUsedThisRound: Int = 0

    var lastReelScored: Boolean = false
    var consecutiveScoredReels: Int = 0
    var wheelNumber: Int = 0
    var activeReelPreviewSauce: Long = 0L
    var activeReelBreakdown: String = ""
    var activeReelTriggeredIds: Set<String> = emptySet()

    val chips = mutableListOf<ChipInstance>()
    val saves = mutableListOf<SaveInstance>()
    val items = mutableListOf<ItemInstance>()
    val allies = mutableListOf<AllyInstance>()
    val purchasedPacks = mutableSetOf<CardCategory>()
    val shopOffers = mutableListOf<ShopOffer>()

    var activeMetaverse: MetaverseDef? = null
    var metaverseEnabled: Boolean = true
    var pendingMultidimensionalMetaverse: MetaverseDef? = null
    var activeAdmin: AdminDef? = null

    private val creatorAppearances = mutableMapOf<String, Int>()
    private val offeredCreators = mutableSetOf<String>()
    var pendingAllyOffer: AllyInstance? = null

    private var metaverseLastSwapMs: Long = System.currentTimeMillis()
    var effectiveMetaverseId: String? = null

    var feedwhackerRemaining: Int = 0
    var lifeReviewAutoRemaining: Int = 0

    var pendingItemUid: String? = null
    var pendingItemMode: String? = null

    private var uidCounter = 1
    private fun nextUid(prefix: String) = "${prefix}_${uidCounter++}"

    private val chipCatalog = listOf(
        "stardom" to "Stardom",
        "slop_savvy" to "Slop Savvy",
        "deep_cut" to "Deep Cut",
        "green" to "Green",
        "adventurous" to "Adventurous",
        "illiteracy" to "Illiteracy",
        "custom_word" to "Custom Word",
        "daily" to "Daily",
        "confident_masc" to "Confident in Masculinity"
    )

    private val virusCatalog = listOf(
        "fuzzy" to "Fuzzy (V)",
        "sporty" to "Sporty (V)"
    )

    private val saveCatalog = listOf(
        Triple("streaker", "Streaker", 1.5),
        Triple("social_butterfly", "Social Butterfly (V)", 0.0),
        Triple("trash_scooper", "Trash Scooper", 0.0),
        Triple("zuck_buck", "Zuck Buck", 10.0),
        Triple("ugly_headset", "Ugly Headset", 0.0),
        Triple("red_pen", "Red Pen", 10.0),
        Triple("kitty_collector", "Kitty Collector", 0.0),
        Triple("doomer", "Doomer", 5.0),
        Triple("gambling_ad", "Gambling Ad", 20.0),
        Triple("geek_bar", "Geek Bar", 0.0),
        Triple("mew", "Mew", 0.0),
        Triple("fanny_pack", "Fanny Pack", 2.0)
    )

    private val itemCatalog = listOf(
        Triple("brick", "Brick", 2.0),
        Triple("clock", "Clock", 2.0),
        Triple("feedwhacker", "Feedwhacker", 10.0),
        Triple("chip_upgrade", "Chip Upgrade", 2.0),
        Triple("mystery_chip", "Mystery Chip", 3.0),
        Triple("chip_dip", "Chip Dip", 0.5),
        Triple("feed_refresh", "Feed Refresh", 1.0),
        Triple("stonks", "Stonks", 2.0),
        Triple("big_red_jar", "Big Red Jar", 2.0)
    )

    private val metaverseCatalog = listOf(
        MetaverseDef("tartarus", "Tartarus"),
        MetaverseDef("life_review", "Life Review"),
        MetaverseDef("irkalla", "Irkalla"),
        MetaverseDef("narak", "Narak"),
        MetaverseDef("house_of_lies", "House of Lies"),
        MetaverseDef("duat", "Duat"),
        MetaverseDef("pandemonium", "Pandemonium"),
        MetaverseDef("a_short_stay", "A Short Stay"),
        MetaverseDef("samsara", "Samsara")
    )

    private val allyArchetypes = listOf(
        "content_dropping" to "Content-Dropping",
        "gifting" to "Gifting",
        "multidimensional" to "Multidimensional",
        "optimizer" to "Optimizer",
        "combative" to "Combative",
        "genius" to "Genius"
    )

    private val adminCatalog = listOf(
        AdminDef("mod_bot_4", "ADMIN-04 // Shadowban", "REDUCE_LIKES_HALF"),
        AdminDef("mod_bot_7", "ADMIN-07 // Throttle", "FIRST_CHIP_DISABLED"),
        AdminDef("mod_bot_10", "ADMIN-10 // Zuck Kernel", "HALF_MULTIPLIER")
    )

    private val nonUsCountries = setOf(
        "canada", "mexico", "brazil", "argentina", "chile", "colombia", "peru",
        "uk", "united kingdom", "england", "scotland", "ireland", "france", "germany",
        "italy", "spain", "portugal", "netherlands", "belgium", "switzerland", "austria",
        "sweden", "norway", "denmark", "finland", "poland", "ukraine", "russia", "greece",
        "turkey", "egypt", "morocco", "nigeria", "kenya", "south africa", "india",
        "pakistan", "china", "japan", "south korea", "korea", "vietnam", "thailand",
        "indonesia", "philippines", "malaysia", "singapore", "australia", "new zealand"
    )

    private val sportsWords = setOf(
        "soccer", "football", "basketball", "baseball", "tennis", "golf", "hockey",
        "cricket", "rugby", "volleyball", "badminton", "boxing", "mma", "ufc",
        "wrestling", "swimming", "track", "marathon", "cycling", "skateboarding",
        "snowboarding", "skiing", "surfing", "lacrosse", "softball", "bowling",
        "pickleball", "fencing", "gymnastics", "row", "rowing", "archery"
    )

    init {
        startNewRun()
    }

    fun startNewRun() {
        phase = Phase.PLAYING
        round = 1
        roundSauce = 0L
        roundTargetMultiplier = 1L
        bankSauce = 0L
        baseReelsPerRound = 20
        reelsRemaining = 20
        reelsScrolledTotal = 0
        itemsUsedThisRound = 0
        lastReelScored = false
        consecutiveScoredReels = 0
        wheelNumber = 0
        activeReelPreviewSauce = 0L
        activeReelBreakdown = ""
        activeReelTriggeredIds = emptySet()

        chips.clear()
        saves.clear()
        items.clear()
        allies.clear()
        purchasedPacks.clear()
        shopOffers.clear()
        creatorAppearances.clear()
        offeredCreators.clear()
        pendingAllyOffer = null
        activeMetaverse = null
        metaverseEnabled = true
        pendingMultidimensionalMetaverse = null
        activeAdmin = null
        feedwhackerRemaining = 0
        lifeReviewAutoRemaining = 0
        pendingItemUid = null
        pendingItemMode = null

        chips.add(ChipInstance(nextUid("chip"), "stardom", "Stardom", isVirus = false, upgrades = 0))
    }

    fun getRoundTarget(): Long {
        val baseReq = if (round >= 10) {
            1666L
        } else {
            var req = 3L
            for (r in 2..round) {
                req *= 2L
            }
            req
        }
        return applyNarakIfActive(baseReq * roundTargetMultiplier)
    }

    fun maxChipSlots(): Int = round

    fun maxSaveSlots(): Int {
        val extra = saves.filter { it.id == "fanny_pack" }.sumOf { it.numericParam.toInt().coerceAtLeast(2) }
        return 3 + extra
    }

    fun currentEffectiveMetaverse(): MetaverseDef? {
        val mv = activeMetaverse ?: return null
        if (!metaverseEnabled && saves.any { it.id == "ugly_headset" }) {
            effectiveMetaverseId = null
            return null
        }
        if (mv.id == "pandemonium") {
            val now = System.currentTimeMillis()
            if (effectiveMetaverseId == null || now - metaverseLastSwapMs >= 60_000L) {
                val others = metaverseCatalog.filter { it.id != "pandemonium" }
                effectiveMetaverseId = others[Random.nextInt(others.size)].id
                metaverseLastSwapMs = now
            }
            return metaverseCatalog.find { it.id == effectiveMetaverseId } ?: mv
        }
        effectiveMetaverseId = mv.id
        return mv
    }

    private fun isNarak(): Boolean = currentEffectiveMetaverse()?.id == "narak"

    private fun applyNarakIfActive(value: Long): Long {
        if (!isNarak()) return value
        val neg = value < 0
        val reversed = abs(value).toString().reversed().toLongOrNull() ?: abs(value)
        return if (neg) -reversed else reversed
    }

    private fun applyRedPenIfActive(value: Double): Double {
        if (value <= 0.0) return value
        if (saves.none { it.id == "red_pen" }) return value
        return ceil(value / 10.0) * 10.0
    }

    fun evaluateActiveReel(t: ReelTelemetry): Pair<Long, String> {
        val mv = currentEffectiveMetaverse()
        val houseOfLies = mv?.id == "house_of_lies"

        val cleanCreator = t.creator.lowercase().trim()
        val matchingAlly = allies.find { it.creator.equals(cleanCreator, ignoreCase = true) && cleanCreator.isNotEmpty() }
        if (matchingAlly != null) {
            activeReelPreviewSauce = 0L
            activeReelTriggeredIds = emptySet()
            activeReelBreakdown = "ALLY [${matchingAlly.archetypeName}] (${t.creator})"
            return 0L to activeReelBreakdown
        }

        var effectiveLikes = if (mv?.id == "tartarus") t.commentsCount else t.likesCount
        if (activeAdmin?.modifierTag == "REDUCE_LIKES_HALF") {
            effectiveLikes /= 2L
        }

        val fullText = buildString {
            append(t.captionText)
            append(' ')
            append(t.ocrAndUiText)
            append(' ')
            append(t.spokenTranscript)
            if (mv?.id == "irkalla") {
                for (c in t.visibleComments) {
                    append(' ')
                    append(c)
                }
            }
        }.lowercase()

        var rawChipSum = 0.0
        val triggered = mutableSetOf<String>()
        val parts = mutableListOf<String>()

        for ((idx, chip) in chips.withIndex()) {
            if (idx == 0 && activeAdmin?.modifierTag == "FIRST_CHIP_DISABLED") continue
            val matched = checkChipCondition(chip, t, effectiveLikes, fullText)
            if (matched) {
                triggered.add(chip.uid)
                val v = chip.baseValue()
                rawChipSum = if (houseOfLies) {
                    if (v < 0) rawChipSum / abs(v).coerceAtLeast(1.0)
                    else rawChipSum + v
                } else {
                    rawChipSum + v
                }
                val sign = if (v >= 0) "+" else ""
                parts.add("${chip.name} (${sign}${v.toInt()})")
            }
        }

        if (mv?.id == "a_short_stay" && abs(t.exactDurationSec - 4.10) < 0.02) {
            rawChipSum += 10_000.0
            parts.add("A Short Stay (+10000)")
        }

        if (mv?.id == "samsara" && wheelNumber != 0) {
            if (houseOfLies) {
                if (wheelNumber > 0) rawChipSum += wheelNumber else rawChipSum /= abs(wheelNumber).coerceAtLeast(1)
            } else {
                rawChipSum += wheelNumber
            }
            val sign = if (wheelNumber > 0) "+" else ""
            parts.add("Samsara Wheel (${sign}${wheelNumber})")
        }

        var mult = 1.0
        for (s in saves) {
            when (s.id) {
                "streaker" -> {
                    if (lastReelScored) {
                        val stackFactor = s.numericParam.coerceAtLeast(1.5).pow(consecutiveScoredReels.coerceAtLeast(1))
                        mult = if (houseOfLies) mult + stackFactor else mult * stackFactor
                    }
                }
                "social_butterfly", "trash_scooper", "kitty_collector", "geek_bar", "mew" -> {
                    val bonus = s.numericParam
                    if (bonus > 0.0) mult += bonus
                }
            }
        }

        if (activeMetaverse?.id == "pandemonium" && metaverseEnabled) {
            mult = if (houseOfLies) mult + 3.0 else mult * 3.0
        }
        if (mv?.id == "duat") {
            val steps = (t.watchSeconds / 0.2).toInt().coerceAtLeast(0)
            val duatMult = (2.0 - steps * 0.1).coerceAtLeast(0.1)
            mult = if (houseOfLies) mult + duatMult else mult * duatMult
        }
        if (activeAdmin?.modifierTag == "HALF_MULTIPLIER") {
            mult *= 0.5
        }

        var finalScore = if (houseOfLies) {
            rawChipSum + (mult - 1.0)
        } else {
            rawChipSum * mult
        }

        finalScore = applyRedPenIfActive(finalScore)
        var finalLong = finalScore.roundToLong()
        finalLong = applyNarakIfActive(finalLong)

        activeReelPreviewSauce = finalLong
        activeReelTriggeredIds = triggered
        activeReelBreakdown = if (parts.isEmpty()) "No Chips Triggered" else parts.joinToString(" • ") + " [x${String.format("%.2f", mult)}]"
        return finalLong to activeReelBreakdown
    }

    private fun checkChipCondition(
        chip: ChipInstance,
        t: ReelTelemetry,
        effectiveLikes: Long,
        fullText: String
    ): Boolean {
        return when (chip.id) {
            "stardom" -> effectiveLikes >= 1_000_000L
            "slop_savvy" -> t.isAiCreatorHeuristic ||
                fullText.contains("#ai") ||
                fullText.contains("midjourney") ||
                fullText.contains("sora") ||
                fullText.contains("ai generated") ||
                fullText.contains("ai art")
            "deep_cut" -> effectiveLikes in 0 until 10_000L
            "green" -> t.greenRatio >= 0.24f
            "adventurous" -> {
                val tokens = fullText.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }.toSet()
                nonUsCountries.any { c ->
                    if (c.contains(" ")) fullText.contains(c) else tokens.contains(c)
                }
            }
            "illiteracy" -> t.captionText.isBlank() && t.ocrAndUiText.isBlank()
            "custom_word" -> {
                val w = chip.customWord.lowercase().trim()
                w.length >= 6 && fullText.contains(w)
            }
            "fuzzy" -> t.animalCount > 0 || t.yamnetLabels.any {
                it.contains("animal") || it.contains("dog") || it.contains("cat") || it.contains("bird") || it.contains("bark") || it.contains("meow")
            }
            "sporty" -> {
                if (t.hasSportsBall) true
                else {
                    val tokens = fullText.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }.toSet()
                    sportsWords.any { tokens.contains(it) }
                }
            }
            "daily" -> Regex("\\bday\\s*#?\\d+\\b", RegexOption.IGNORE_CASE).containsMatchIn(fullText)
            "confident_masc" -> t.pinkPurpleRatio >= 0.20f
            else -> false
        }
    }

    fun commitReelScrolled(t: ReelTelemetry): Boolean {
        if (phase != Phase.PLAYING) return false

        if (feedwhackerRemaining > 0) {
            feedwhackerRemaining--
            return feedwhackerRemaining > 0
        }

        reelsScrolledTotal++
        val cleanCreator = t.creator.lowercase().trim()
        if (cleanCreator.isNotEmpty()) {
            creatorAppearances[cleanCreator] = (creatorAppearances[cleanCreator] ?: 0) + 1
        }

        for (s in saves) {
            when (s.id) {
                "social_butterfly" -> if (t.personCount > 0) s.numericParam += 0.01 * t.personCount
                "kitty_collector" -> if (t.catCount > 0) s.numericParam += 0.2
                "geek_bar" -> s.numericParam += 0.01
            }
        }

        val matchingAlly = allies.find { it.creator.equals(cleanCreator, ignoreCase = true) && cleanCreator.isNotEmpty() }
        if (matchingAlly != null) {
            triggerAllyEffect(matchingAlly)
        } else {
            val (earned, _) = evaluateActiveReel(t)
            roundSauce += earned
            bankSauce += earned

            val hadSauce = earned > 0L
            if (hadSauce) {
                consecutiveScoredReels = if (lastReelScored) consecutiveScoredReels + 1 else 1
                lastReelScored = true
                if (currentEffectiveMetaverse()?.id == "samsara") wheelNumber++
            } else {
                consecutiveScoredReels = 0
                lastReelScored = false
                if (currentEffectiveMetaverse()?.id == "samsara") wheelNumber--
            }

            val iter = chips.iterator()
            while (iter.hasNext()) {
                val c = iter.next()
                if (c.isVirus) {
                    if (activeReelTriggeredIds.contains(c.uid)) {
                        c.cleanStreak = 0
                    } else {
                        c.cleanStreak++
                        if (c.cleanStreak >= 10) {
                            iter.remove()
                        }
                    }
                }
            }
        }

        reelsRemaining--
        if (lifeReviewAutoRemaining > 0) {
            lifeReviewAutoRemaining--
        }

        if (reelsRemaining <= 0) {
            finishRound()
            return false
        }

        return lifeReviewAutoRemaining > 0
    }

    private fun triggerAllyEffect(ally: AllyInstance) {
        when (ally.archetypeId) {
            "content_dropping" -> reelsRemaining += 4
            "gifting" -> {
                val pick = itemCatalog[Random.nextInt(itemCatalog.size)]
                items.add(ItemInstance(nextUid("item"), pick.first, pick.second, pick.third))
            }
            "multidimensional" -> {
                val choices = metaverseCatalog.filter { it.id != activeMetaverse?.id }
                pendingMultidimensionalMetaverse = choices[Random.nextInt(choices.size)]
            }
            "optimizer" -> {
                val nonVirus = chips.filter { !it.isVirus }
                if (nonVirus.isNotEmpty()) {
                    nonVirus[Random.nextInt(nonVirus.size)].upgrades++
                }
            }
            "combative" -> {
                chips.removeAll { it.isVirus }
            }
            "genius" -> {
                for (s in saves) {
                    when (s.id) {
                        "social_butterfly", "trash_scooper", "kitty_collector", "geek_bar", "mew" -> {
                            s.numericParam += 0.1
                        }
                        "streaker" -> {
                            s.numericParam = (if (s.numericParam <= 0.0) 1.5 else s.numericParam) + 0.1
                        }
                    }
                }
            }
        }
    }

    fun acceptMultidimensionalSwap(accept: Boolean) {
        if (accept && pendingMultidimensionalMetaverse != null) {
            activeMetaverse = pendingMultidimensionalMetaverse
            metaverseEnabled = true
        }
        pendingMultidimensionalMetaverse = null
    }

    private fun finishRound() {
        for (s in saves.filter { it.id == "gambling_ad" }) {
            val winChance = (s.numericParam.coerceAtLeast(20.0) / 100.0).coerceAtMost(0.95)
            if (Random.nextDouble() < winChance) {
                bankSauce += roundSauce
                roundSauce *= 2L
            } else {
                val loss = (roundSauce * 0.05).roundToLong()
                roundSauce = (roundSauce - loss).coerceAtLeast(0L)
                bankSauce = (bankSauce - loss).coerceAtLeast(0L)
            }
        }

        val target = getRoundTarget()
        if (roundSauce < target) {
            val doomer = saves.find { it.id == "doomer" }
            if (doomer != null) {
                val bonusReels = doomer.numericParam.toInt().coerceAtLeast(5)
                saves.remove(doomer)
                reelsRemaining = bonusReels
                return
            }
            phase = Phase.GAME_OVER
            return
        }

        if (itemsUsedThisRound == 0) {
            for (s in saves.filter { it.id == "mew" }) {
                s.numericParam += 1.5
            }
        }

        if (round >= 10) {
            phase = Phase.VICTORY
            return
        }

        val eligibleCreators = creatorAppearances.filter { (creator, count) ->
            count >= 2 &&
                !offeredCreators.contains(creator) &&
                allies.none { it.creator.equals(creator, ignoreCase = true) }
        }.keys.toList()

        if (eligibleCreators.isNotEmpty()) {
            val chosenCreator = eligibleCreators[Random.nextInt(eligibleCreators.size)]
            offeredCreators.add(chosenCreator)
            val arch = allyArchetypes[Random.nextInt(allyArchetypes.size)]
            pendingAllyOffer = AllyInstance(chosenCreator, arch.first, arch.second)
            phase = Phase.ALLY_OFFER
        } else {
            openShop()
        }
    }

    fun resolveAllyOffer(recruit: Boolean) {
        val offer = pendingAllyOffer
        if (recruit && offer != null) {
            allies.add(offer)
        }
        pendingAllyOffer = null
        openShop()
    }

    fun openShop() {
        phase = Phase.SHOP
        generateShopOffers()
    }

    fun generateShopOffers() {
        shopOffers.clear()
        val pool = mutableListOf<CardCategory>()
        val allCats = listOf(
            CardCategory.CHIP,
            CardCategory.SAVE,
            CardCategory.ITEM,
            CardCategory.METAVERSE,
            CardCategory.PACK
        )
        for (c in allCats) {
            val weight = if (purchasedPacks.contains(c)) 4 else 1
            repeat(weight) { pool.add(c) }
        }

        repeat(4) { idx ->
            val cat = pool[Random.nextInt(pool.size)]
            shopOffers.add(createOfferForCategory(idx, cat))
        }
    }

    private fun createOfferForCategory(idx: Int, cat: CardCategory): ShopOffer {
        return when (cat) {
            CardCategory.CHIP -> {
                val pick = chipCatalog[Random.nextInt(chipCatalog.size)]
                val baseCost = if (purchasedPacks.contains(CardCategory.CHIP)) 4L else 3L
                ShopOffer("offer_$idx", cat, pick.first, pick.second, baseCost)
            }
            CardCategory.SAVE -> {
                val pick = saveCatalog[Random.nextInt(saveCatalog.size)]
                ShopOffer("offer_$idx", cat, pick.first, pick.second, 6L)
            }
            CardCategory.ITEM -> {
                val pick = itemCatalog[Random.nextInt(itemCatalog.size)]
                ShopOffer("offer_$idx", cat, pick.first, pick.second, 5L)
            }
            CardCategory.METAVERSE -> {
                val pick = metaverseCatalog[Random.nextInt(metaverseCatalog.size)]
                ShopOffer("offer_$idx", cat, pick.id, pick.name, 9L)
            }
            CardCategory.PACK -> {
                val targets = listOf(
                    CardCategory.CHIP to "Chip Expansion Pack",
                    CardCategory.SAVE to "Save Expansion Pack",
                    CardCategory.ITEM to "Item Expansion Pack",
                    CardCategory.METAVERSE to "Metaverse Expansion Pack"
                )
                val pick = targets[Random.nextInt(targets.size)]
                ShopOffer("offer_$idx", CardCategory.PACK, pick.first.name, pick.second, 8L)
            }
        }
    }

    fun getEffectiveShopCost(baseCost: Long): Long {
        var discountPct = 0.0
        for (s in saves.filter { it.id == "zuck_buck" }) {
            discountPct += s.numericParam.coerceAtLeast(10.0)
        }
        val mult = (1.0 - (discountPct.coerceAtMost(80.0) / 100.0))
        val raw = max(1L, (baseCost * mult).roundToLong())
        return applyNarakIfActive(raw)
    }

    fun buyShopOffer(offerId: String, customWordInput: String = ""): Boolean {
        if (phase != Phase.SHOP) return false
        val offer = shopOffers.find { it.offerId == offerId && !it.sold } ?: return false
        val cost = getEffectiveShopCost(offer.baseCost)
        if (bankSauce < cost) return false

        when (offer.category) {
            CardCategory.CHIP -> {
                if (chips.size >= maxChipSlots()) return false
                val cleanedWord = customWordInput.trim()
                if (offer.refId == "custom_word" && cleanedWord.length < 6) return false
                val upg = if (purchasedPacks.contains(CardCategory.CHIP)) 1 else 0
                chips.add(
                    ChipInstance(
                        uid = nextUid("chip"),
                        id = offer.refId,
                        name = if (offer.refId == "custom_word") "\"$cleanedWord\"" else offer.name,
                        isVirus = false,
                        upgrades = upg,
                        customWord = cleanedWord
                    )
                )
            }
            CardCategory.SAVE -> {
                if (saves.size >= maxSaveSlots()) return false
                val def = saveCatalog.find { it.first == offer.refId }
                val initParam = (def?.third ?: 0.0) * (if (purchasedPacks.contains(CardCategory.SAVE)) 1.5 else 1.0)
                saves.add(SaveInstance(nextUid("save"), offer.refId, offer.name, initParam))
            }
            CardCategory.ITEM -> {
                val def = itemCatalog.find { it.first == offer.refId }
                val initParam = (def?.third ?: 1.0) * (if (purchasedPacks.contains(CardCategory.ITEM)) 2.0 else 1.0)
                items.add(ItemInstance(nextUid("item"), offer.refId, offer.name, initParam))
            }
            CardCategory.METAVERSE -> {
                val mv = metaverseCatalog.find { it.id == offer.refId } ?: return false
                activeMetaverse = mv
                metaverseEnabled = true
            }
            CardCategory.PACK -> {
                val targetCat = runCatching { CardCategory.valueOf(offer.refId) }.getOrNull() ?: return false
                purchasedPacks.add(targetCat)
            }
        }

        bankSauce -= cost
        offer.sold = true
        return true
    }

    fun startNextRound() {
        if (phase != Phase.SHOP) return
        round++
        roundSauce = 0L
        roundTargetMultiplier = 1L
        itemsUsedThisRound = 0
        lastReelScored = false
        consecutiveScoredReels = 0
        pendingItemUid = null
        pendingItemMode = null

        var startingReels = baseReelsPerRound
        if (activeMetaverse?.id == "life_review" && metaverseEnabled) {
            startingReels *= 2
            lifeReviewAutoRemaining = startingReels
        } else {
            lifeReviewAutoRemaining = 0
        }
        reelsRemaining = startingReels

        if (round == 3 || round == 6 || round == 9) {
            val v = virusCatalog[Random.nextInt(virusCatalog.size)]
            chips.add(ChipInstance(nextUid("virus"), v.first, v.second, isVirus = true, upgrades = 0))
        }

        activeAdmin = when (round) {
            4 -> adminCatalog[0]
            7 -> adminCatalog[1]
            10 -> adminCatalog[2]
            else -> null
        }

        phase = Phase.PLAYING
    }

    fun toggleMetaversePower() {
        if (saves.any { it.id == "ugly_headset" } && activeMetaverse != null) {
            metaverseEnabled = !metaverseEnabled
        }
    }

    fun activateItem(itemUid: String): Boolean {
        val item = items.find { it.uid == itemUid } ?: return false
        when (item.id) {
            "brick" -> {
                val allBricks = items.filter { it.id == "brick" }
                val count = allBricks.size
                items.removeAll { it.id == "brick" }
                itemsUsedThisRound += count
                for (s in saves.filter { it.id == "trash_scooper" }) {
                    s.numericParam += 0.1 * count
                }
                val bonus = activeReelPreviewSauce * ((1L shl count) - 1L)
                roundSauce += bonus
                bankSauce += bonus
                return false
            }
            "clock" -> {
                val addReels = item.numericParam.toInt().coerceAtLeast(2)
                baseReelsPerRound += addReels
                if (phase == Phase.PLAYING) reelsRemaining += addReels
                consumeItem(item)
                return false
            }
            "feedwhacker" -> {
                val skipCount = item.numericParam.toInt().coerceAtLeast(10)
                consumeItem(item)
                if (phase == Phase.PLAYING) {
                    feedwhackerRemaining += skipCount
                    return true
                }
                return false
            }
            "chip_upgrade" -> {
                if (chips.isEmpty()) return false
                pendingItemUid = item.uid
                pendingItemMode = "CHIP_UPGRADE"
                return false
            }
            "mystery_chip" -> {
                if (chips.isEmpty()) return false
                pendingItemUid = item.uid
                pendingItemMode = "MYSTERY_CHIP"
                return false
            }
            "chip_dip" -> {
                if (chips.isEmpty()) return false
                pendingItemUid = item.uid
                pendingItemMode = "CHIP_DIP"
                return false
            }
            "feed_refresh" -> {
                consumeItem(item)
                if (phase == Phase.SHOP) generateShopOffers()
                return false
            }
            "stonks" -> {
                pendingItemUid = item.uid
                pendingItemMode = "STONKS"
                return false
            }
            "big_red_jar" -> {
                val mult = item.numericParam.toLong().coerceAtLeast(2L)
                val gain = roundSauce * (mult - 1L)
                roundSauce *= mult
                bankSauce += gain
                roundTargetMultiplier *= mult
                consumeItem(item)
                return false
            }
        }
        return false
    }

    fun resolveItemTarget(targetUid: String): Boolean {
        val itemUid = pendingItemUid ?: return false
        val mode = pendingItemMode ?: return false
        val item = items.find { it.uid == itemUid } ?: return false

        when (mode) {
            "CHIP_UPGRADE" -> {
                val chip = chips.find { it.uid == targetUid } ?: return false
                chip.upgrades += 1
            }
            "MYSTERY_CHIP" -> {
                val idx = chips.indexOfFirst { it.uid == targetUid }
                if (idx < 0) return false
                val nonCustom = chipCatalog.filter { it.first != "custom_word" }
                val pick = nonCustom[Random.nextInt(nonCustom.size)]
                chips[idx] = ChipInstance(nextUid("chip"), pick.first, pick.second, isVirus = false, upgrades = 3)
            }
            "CHIP_DIP" -> {
                val chip = chips.find { it.uid == targetUid } ?: return false
                chips.remove(chip)
                val halfTarget = getRoundTarget() / 2L
                roundSauce += halfTarget
                bankSauce += halfTarget
            }
            "STONKS" -> {
                val save = saves.find { it.uid == targetUid }
                val otherItem = items.find { it.uid == targetUid && it.uid != item.uid }
                if (save != null) {
                    save.numericParam = if (save.numericParam == 0.0) 0.2 else save.numericParam * 2.0
                } else if (otherItem != null) {
                    otherItem.numericParam *= 2.0
                } else {
                    return false
                }
            }
        }

        pendingItemUid = null
        pendingItemMode = null
        consumeItem(item)
        return true
    }

    fun cancelItemTarget() {
        pendingItemUid = null
        pendingItemMode = null
    }

    private fun consumeItem(item: ItemInstance) {
        items.remove(item)
        itemsUsedThisRound++
        for (s in saves.filter { it.id == "trash_scooper" }) {
            s.numericParam += 0.1
        }
    }

    fun toJsonState(telemetry: ReelTelemetry): String {
        val root = JSONObject()
        root.put("phase", phase.name)
        root.put("round", round)
        root.put("roundSauce", applyNarakIfActive(roundSauce))
        root.put("roundTarget", getRoundTarget())
        root.put("bankSauce", applyNarakIfActive(bankSauce))
        root.put("reelsRemaining", applyNarakIfActive(reelsRemaining.toLong()))
        root.put("maxChips", maxChipSlots())
        root.put("maxSaves", maxSaveSlots())
        root.put("previewSauce", activeReelPreviewSauce)
        root.put("previewBreakdown", activeReelBreakdown)
        root.put("feedwhackerRemaining", feedwhackerRemaining)
        root.put("lifeReviewAutoRemaining", lifeReviewAutoRemaining)
        root.put("captureActive", SharedMediaPipeBus.captureActive)

        val effMv = currentEffectiveMetaverse()
        if (activeMetaverse != null) {
            val mvObj = JSONObject()
            mvObj.put("id", activeMetaverse!!.id)
            mvObj.put("name", activeMetaverse!!.name)
            mvObj.put("effectiveName", effMv?.name ?: "OFF")
            mvObj.put("enabled", metaverseEnabled)
            mvObj.put("canToggle", saves.any { it.id == "ugly_headset" })
            mvObj.put("wheel", wheelNumber)
            root.put("metaverse", mvObj)
        }
        if (pendingMultidimensionalMetaverse != null) {
            root.put("pendingMvName", pendingMultidimensionalMetaverse!!.name)
        }
        if (activeAdmin != null) {
            val adObj = JSONObject()
            adObj.put("name", activeAdmin!!.name)
            adObj.put("tag", activeAdmin!!.modifierTag)
            root.put("admin", adObj)
        }

        if (pendingAllyOffer != null) {
            val alObj = JSONObject()
            alObj.put("creator", pendingAllyOffer!!.creator)
            alObj.put("archetype", pendingAllyOffer!!.archetypeName)
            root.put("pendingAlly", alObj)
        }

        if (pendingItemMode != null) {
            root.put("pendingItemMode", pendingItemMode)
        }

        val chipsArr = JSONArray()
        for (c in chips) {
            val o = JSONObject()
            o.put("uid", c.uid)
            o.put("id", c.id)
            o.put("name", c.name)
            o.put("isVirus", c.isVirus)
            o.put("upgrades", c.upgrades)
            o.put("value", c.baseValue().toInt())
            o.put("cleanStreak", c.cleanStreak)
            o.put("triggered", activeReelTriggeredIds.contains(c.uid))
            chipsArr.put(o)
        }
        root.put("chips", chipsArr)

        val savesArr = JSONArray()
        for (s in saves) {
            val o = JSONObject()
            o.put("uid", s.uid)
            o.put("id", s.id)
            o.put("name", s.name)
            o.put("param", String.format("%.2f", s.numericParam))
            savesArr.put(o)
        }
        root.put("saves", savesArr)

        val itemsArr = JSONArray()
        for (it in items) {
            val o = JSONObject()
            o.put("uid", it.uid)
            o.put("id", it.id)
            o.put("name", it.name)
            o.put("param", String.format("%.1f", it.numericParam))
            itemsArr.put(o)
        }
        root.put("items", itemsArr)

        val alliesArr = JSONArray()
        for (al in allies) {
            val o = JSONObject()
            o.put("creator", al.creator)
            o.put("archetype", al.archetypeName)
            alliesArr.put(o)
        }
        root.put("allies", alliesArr)

        val shopArr = JSONArray()
        for (of in shopOffers) {
            val o = JSONObject()
            o.put("offerId", of.offerId)
            o.put("category", of.category.name)
            o.put("refId", of.refId)
            o.put("name", of.name)
            o.put("cost", getEffectiveShopCost(of.baseCost))
            o.put("sold", of.sold)
            shopArr.put(o)
        }
        root.put("shopOffers", shopArr)

        val telObj = JSONObject()
        telObj.put("creator", telemetry.creator.ifEmpty { "@unknown" })
        telObj.put("likes", telemetry.likesCount)
        telObj.put("comments", telemetry.commentsCount)
        telObj.put("objects", telemetry.detectedObjects.joinToString(", "))
        telObj.put("greenPct", (telemetry.greenRatio * 100).toInt())
        telObj.put("pinkPct", (telemetry.pinkPurpleRatio * 100).toInt())
        telObj.put("watchSec", String.format("%.1f", telemetry.watchSeconds))
        root.put("telemetry", telObj)

        return root.toString()
    }
}
