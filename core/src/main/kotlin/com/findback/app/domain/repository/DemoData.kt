package com.findback.app.domain.repository
import com.findback.app.domain.model.*
object DemoData {
    fun state(now: Long = System.currentTimeMillis()): AppState {
        val hung = User("hung", "Hung Nguyen", "hung@findback.demo", trustScore = 96, rating = 4.9, reviewCount = 32, successfulReturns = 12, itemsProtected = 2, matchesResolved = 8, isVerified = true)
        val alex = User("alex", "Alex Tran", "alex@findback.demo", trustScore = 92, rating = 4.8, reviewCount = 21, successfulReturns = 10, isVerified = true)
        fun item(id: String, title: String, cat: String, brand: String, color: String, type: ItemType, lat: Double, lon: Double) = Item(id, if (type == ItemType.LOST)"hung" else "alex", type, title, "$color $brand $title in good condition. Seen near the park entrance.", cat, brand, color, listOf("demo:$cat"), lat, lon, "Central Park · demo", now-3_600_000, now-(if (type == ItemType.LOST)7_200_000 else 3_600_000))
        val items = listOf(
        item("lost-airpods", "AirPods Pro 2", "Headphones", "Apple", "White", ItemType.LOST, 10.777, 106.695),
        item("found-airpods", "AirPods Pro 2", "Headphones", "Apple", "White", ItemType.FOUND, 10.779, 106.696),
        item("lost-wallet", "Brown Wallet", "Wallet", "", "Brown", ItemType.LOST, 10.776, 106.693),
        item("found-wallet", "Brown Wallet", "Wallet", "", "Brown", ItemType.FOUND, 10.779, 106.696),
        item("lost-id", "Student ID Card", "Student ID", "", "Blue", ItemType.LOST, 10.777, 106.695),
        item("found-id", "Student ID Card", "Student ID", "", "Blue", ItemType.FOUND, 10.778, 106.695),
        item("found-bag", "Black Backpack", "Bag", "Nike", "Black", ItemType.FOUND, 10.778, 106.694),
        item("found-phone", "iPhone", "Phone", "Apple", "Purple", ItemType.FOUND, 10.775, 106.692)
        )
        val chat = Chat("demo-chat", "found-bag", listOf("hung", "alex"), "I found a backpack near the library.", now-600_000)
        return AppState(ready = true, users = listOf(hung, alex), items = items, chats = listOf(chat), messages = listOf(Message("demo-message", chat.id, "alex", "I found a backpack near the library. Please describe a hidden detail before we arrange a return.", createdAt = now-600_000, participantIds = chat.participantIds)), protectedItems = listOf(
        ProtectedItem("demo-laptop", "hung", "MacBook Pro", "Laptop", "Home", "d9ab02ef-7e48-46b0-9e4e-a27a8ba55062"),
        ProtectedItem("demo-backpack", "hung", "Backpack", "Bag", "Office", "43e71f22-7919-4f3e-908f-1c11b06e117b")
        ))
    }
}
