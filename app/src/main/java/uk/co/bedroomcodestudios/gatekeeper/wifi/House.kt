package uk.co.bedroomcodestudios.gatekeeper.wifi

/**
 * A typical 2-up-2-down terraced house (bathroom upstairs over the kitchen extension),
 * measured in metres. x = across the house (0..5), y = from the front wall (0) to the back.
 */
data class Room(
    val id: String,
    val name: String,
    val floor: Int,        // 0 = ground, 1 = upstairs
    val x0: Float, val y0: Float,
    val x1: Float, val y1: Float,
    val router: Boolean = false,
)

object House {
    const val WIDTH = 5f
    const val DEPTH = 11.5f

    val rooms = listOf(
        Room("hall", "Hall & stairs", 0, 0f, 0f, 1.1f, 4f),
        Room("front", "Front room", 0, 1.1f, 0f, 5f, 4f, router = true),
        Room("back", "Back room", 0, 0f, 4f, 5f, 8f),
        Room("kitchen", "Kitchen", 0, 0f, 8f, 3f, 11.5f),
        Room("bed1", "Front bedroom", 1, 0f, 0f, 5f, 4f),
        Room("landing", "Landing", 1, 0f, 4f, 1.6f, 8f),
        Room("bed2", "Back bedroom", 1, 1.6f, 4f, 5f, 8f),
        Room("bath", "Bathroom", 1, 0f, 8f, 3f, 11.5f),
    )

    fun byId(id: String): Room? = rooms.firstOrNull { it.id == id }
}
