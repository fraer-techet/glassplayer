package com.p1dor.glass

val characters = listOf("Знакомое", "Микс", "Новое")

private suspend fun safe(block: suspend () -> List<Track>): List<Track> = try {
    block()
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    emptyList()
}

private suspend fun scLink(t: Track): String? =
    t.sc ?: safe { Sc.load(query(t), Mode.SEARCH).tracks }.firstOrNull()?.sc

/** «Моя волна»: берём несколько «зёрен» из вкуса и тянем похожие треки */
suspend fun buildWave(store: Store, genre: String? = null, around: Track? = null, exclude: Set<String> = emptySet()): List<Track> {
    val taste = store.likes + store.history.take(30)
    var seeds = when {
        around != null -> listOf(around)
        genre != null -> safe { Sc.load(genre, Mode.SEARCH).tracks }.shuffled().take(3)
        else -> taste.shuffled().take(3)
    }
    if (seeds.isEmpty() && store.nick.isNotBlank())
        seeds = safe { Sc.load(store.nick, Mode.LIKES).tracks }.shuffled().take(3)

    var found = seeds.flatMap { s -> scLink(s)?.let { link -> safe { Sc.related(link) } } ?: emptyList() }
    if (found.isEmpty()) found = safe { Sc.load(genre ?: "new music", Mode.SEARCH).tracks }

    val knownArtists = taste.map { it.artist }.toSet()
    var pool = found.distinctBy { it.key }.filter { it.key !in store.dislikes && it.key !in exclude }
    if (store.character == 2) pool.filter { it.artist !in knownArtists }.let { if (it.size >= 5) pool = it }
    if (store.character == 0) pool = pool + store.likes.filter { it.key !in exclude }.shuffled().take(pool.size / 2 + 3)

    // не ставим одного артиста два раза подряд
    val rest = pool.distinctBy { it.key }.shuffled().toMutableList()
    val out = mutableListOf<Track>()
    while (rest.isNotEmpty()) {
        val i = rest.indexOfFirst { it.artist != out.lastOrNull()?.artist }.coerceAtLeast(0)
        out += rest.removeAt(i)
    }
    return out.take(25)
}

data class Post(val reason: String, val track: Track)

suspend fun buildFeed(store: Store): List<Post> {
    val posts = mutableListOf<Post>()
    store.follows.shuffled().take(5).forEach { url ->
        safe { Sc.load(url, Mode.TRACKS).tracks }.take(3).forEach { posts += Post("Из твоих подписок", it) }
    }
    (store.likes + store.history.take(20)).shuffled().take(3).forEach { seed ->
        val link = scLink(seed) ?: return@forEach
        safe { Sc.related(link) }.shuffled().take(5).forEach { posts += Post("Похоже на «${seed.title}»", it) }
    }
    if (store.nick.isNotBlank())
        safe { Sc.load(store.nick, Mode.LIKES).tracks }.take(8).forEach { posts += Post("Ты лайкал в SoundCloud", it) }
    if (posts.isEmpty())
        safe { Sc.load("new music", Mode.SEARCH).tracks }.forEach { posts += Post("Для начала", it) }
    return posts.distinctBy { it.track.key }.filter { it.track.key !in store.dislikes }.shuffled()
}
