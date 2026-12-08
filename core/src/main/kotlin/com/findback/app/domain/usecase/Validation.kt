package com.findback.app.domain.usecase
import com.findback.app.domain.model.*
object Validation {
    fun login(email: String, password: String): String? = when {
        !email.trim().matches(Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) -> "Enter a valid email address."
        password.isBlank() -> "Enter your password."
        else -> null
    }
    fun registration(name: String, email: String, password: String, confirm: String, terms: Boolean): String? = when {
        name.trim().length !in 2..80 -> "Your name must contain 2–80 characters."
        login(email, password) != null -> login(email, password)
        password.length !in 8..128 || !password.any { it.isLetter() } || !password.any { it.isDigit() } -> "Use 8–128 characters with a letter and a number."
        confirm != password -> "The passwords do not match."
        !terms -> "Please agree to the terms."
        else -> null
    }
    fun report(d: ReportDraft, now: Long = System.currentTimeMillis()): String? = when {
        d.title.trim().length !in 3..100 -> "Give your item a title of 3–100 characters."
        d.category !in categories -> "Choose a category."
        d.description.trim().length !in 10..2000 -> "Add a description of 10–2000 characters."
        d.privateDetails.length>1000 -> "Private details must be under 1000 characters."
        d.brand.length>80 || d.color.length>60 || d.reward.length>120 -> "Some fields are too long."
        d.images.size>5 -> "Choose up to 5 photos."
        d.locationName.trim().length !in 2..150 -> "Choose a location."
        !d.latitude.isFinite() || !d.longitude.isFinite() || d.latitude !in -90.0..90.0 || d.longitude !in -180.0..180.0 -> "Choose a valid map location."
        d.date <= 0 || d.date>now+300_000 -> "The item date cannot be in the future."
        else -> null
    }
    fun requireValid(error: String?) { require(error == null) { error.orEmpty() } }
}
