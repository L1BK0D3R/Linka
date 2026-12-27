package com.han.linka

/**
 * Quick-search chips for the GIF and emoji search rows (v2.19).
 * One horizontally scrollable row each; order is most-used first,
 * reactions/greetings before animals/topics. GIF terms are GIPHY
 * queries ("trending" is the blank-query trending feed); emoji terms
 * all have EmojiSearch aliases so every chip returns results.
 */
object SearchChips {
    val gif: List<String> = listOf(
        "trending", "funny", "love", "happy", "sad", "wow", "thanks",
        "good morning", "good night", "hello", "bye", "yes", "no",
        "please", "sorry", "congratulations", "birthday", "laugh",
        "cry", "angry", "clap", "thumbs up", "facepalm", "shrug",
        "wink", "kiss", "hug", "cat", "dog", "dance"
    )

    val emoji: List<String> = listOf(
        "love", "happy", "laugh", "cry", "sad", "angry", "kiss",
        "sleep", "cool", "wow", "thanks", "birthday", "party",
        "cat", "dog", "fire", "star", "heart", "food", "coffee",
        "money", "music", "flower", "sun", "moon", "rain", "gift"
    )
}
