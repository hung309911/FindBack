package com.findback.app.domain.usecase
import com.findback.app.domain.model.*
import java.text.Normalizer
import kotlin.math.*
interface AIMatchingService {
    fun calculateTextSimilarity(a: String, b: String): Int
    fun calculateImageSimilarity(a: List<String>, b: List<String>): Int?
    fun calculateLocationSimilarity(a: Item, b: Item): Int
    fun calculateTimeSimilarity(a: Item, b: Item): Int
    fun calculateOverallScore(a: Item, b: Item): Pair<Int, MatchBreakdown>
    fun findMatches(items: List<Item>): List<ItemMatch>
}
/** Explainable heuristic, not an ownership verifier or an image recognition model. */
class MockAIMatchingService : AIMatchingService {
    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").replace('đ', 'd')
    private fun tokens(s: String) = norm(s).split(Regex("[^a-z0-9]+")).filter { it.length>1 && it !in setOf("the", "and", "with", "found", "lost", "near", "at", "my", "in", "a", "an", "it") }.toSet()
    override fun calculateTextSimilarity(a: String, b: String): Int { val x = tokens(a)
        val y = tokens(b)
        return if (x.isEmpty() || y.isEmpty()) 0 else ((x intersect y).size*100.0/(x union y).size).roundToInt() }
    override fun calculateImageSimilarity(a: List<String>, b: List<String>): Int? = null
    override fun calculateLocationSimilarity(a: Item, b: Item) = (100*(1-distanceKm(a.latitude, a.longitude, b.latitude, b.longitude)/10)).roundToInt().coerceIn(0, 100)
    override fun calculateTimeSimilarity(a: Item, b: Item) = (100*(1-abs(a.lostOrFoundDate-b.lostOrFoundDate)/1_209_600_000.0)).roundToInt().coerceIn(0, 100)
    private fun same(a: String, b: String): Int? = if (a.isBlank() || b.isBlank()) null else if (norm(a.trim()) == norm(b.trim())) 100 else 0
    override fun calculateOverallScore(a: Item, b: Item): Pair<Int, MatchBreakdown> {
        val d = MatchBreakdown(if (a.category == b.category) 100 else 0, same(a.brand, b.brand), same(a.color, b.color), calculateTextSimilarity(a.title+" "+a.description, b.title+" "+b.description), calculateLocationSimilarity(a, b), calculateTimeSimilarity(a, b), calculateImageSimilarity(a.images, b.images))
        val parts = listOf(d.category to 25, d.brand to 10, d.color to 10, d.text to 20, d.location to 15, d.time to 10, d.image to 10).filter { it.first != null }
        return (parts.sumOf { it.first!!*it.second }.toDouble()/parts.sumOf { it.second }).roundToInt() to d
    }
    override fun findMatches(items: List<Item>): List<ItemMatch> {
        val active = items.filter { it.matchEnabled && it.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED) }
        return active.filter { it.type == ItemType.LOST }.flatMap { lost ->
            active.filter { it.type == ItemType.FOUND && it.ownerId != lost.ownerId && it.category == lost.category && it.lostOrFoundDate >= lost.lostOrFoundDate-86_400_000 }.mapNotNull { found ->
                val (score, detail) = calculateOverallScore(lost, found)
                if (score<60) null else ItemMatch("${lost.id}_${found.id}", lost.id, found.id, score, detail, participantIds = listOf(lost.ownerId, found.ownerId))
            }
        }.sortedByDescending { it.score }
    }
    companion object {
        fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2-lat1)
            val dLon = Math.toRadians(lon2-lon1)
            val a = sin(dLat/2).pow(2)+cos(Math.toRadians(lat1))*cos(Math.toRadians(lat2))*sin(dLon/2).pow(2)
            return 6371*2*atan2(sqrt(a.coerceIn(0.0, 1.0)), sqrt((1-a).coerceIn(0.0, 1.0)))
        }
    }
}
