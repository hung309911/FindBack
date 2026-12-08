package com.findback.app.domain.usecase
import java.text.Normalizer
import kotlin.math.roundToInt

/** Consistency checklist only. It cannot prove ownership or verify photo history. */
object EvidenceAssessment {
    private fun tokens(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").replace('đ', 'd').split(Regex("[^a-z0-9]+")).filter {it.length >= 3 && it !in setOf("the", "and", "with", "item", "have", "found", "lost", "small", "cua", "toi", "mot", "chiec")}.toSet()
    fun score(hidden: String, answer: String, proofCount: Int, verified: Boolean, trustScore: Int): Int? {
        val reference = tokens(hidden)
        if (reference.size<2)return null
        val overlap = (reference intersect tokens(answer)).size.toDouble()/reference.size
        return ((overlap*60).roundToInt()+(if (proofCount>0)20 else 0)+(if (verified)10 else 0)+(if (trustScore >= 70)10 else 0)).coerceIn(0, 100)
    }
}
