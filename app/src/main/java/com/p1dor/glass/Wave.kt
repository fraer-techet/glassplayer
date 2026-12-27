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
    val taste = store.likes + store.reposts + store.history.take(30) + store.localTracks.shuffled().take(20)
    var seeds = when {
        around != null -> listOf(around)
        genre != null -> safe { Sc.load(genre, Mode.SEARCH).tracks }.shuffled().take(3)
        else -> seedsFrom(store, taste, 4)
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
    // вкус влияет на порядок: любимые артисты выше, но с долей случайности
    val rest = pool.distinctBy { it.key }.ranked { store.taste(it.artist) + Math.random() * 8 }.toMutableList()
    val out = mutableListOf<Track>()
    while (rest.isNotEmpty()) {
        val i = rest.indexOfFirst { it.artist != out.lastOrNull()?.artist }.coerceAtLeast(0)
        out += rest.removeAt(i)
    }
    return out.take(25)
}

private fun <T> List<T>.ranked(score: (T) -> Double): List<T> =
    map { it to score(it) }.sortedByDescending { it.second }.map { it.first }

data class Post(val reason: String, val track: Track)

/** Случайные «зёрна», причём любимые артисты выпадают чаще */
private fun seedsFrom(store: Store, pool: List<Track>, n: Int): List<Track> =
    pool.distinctBy { it.key }.ranked { Math.random() * (2 + store.taste(it.artist).coerceAtLeast(0)) }
        .distinctBy { it.artist }.take(n)

/** Лента строится из лайков, репостов, истории, файлов на телефоне и подписок */
suspend fun buildFeed(store: Store): List<Post> {
    val posts = mutableListOf<Post>()
    store.follows.shuffled().take(4).forEach { url ->
        safe { Sc.load(url, Mode.TRACKS).tracks }.take(3).forEach { posts += Post("Из твоих подписок", it) }
    }
    val mine = store.likes + store.reposts + store.history.take(30) + store.localTracks.shuffled().take(20)
    seedsFrom(store, mine, 5).forEach { seed ->
        val link = scLink(seed) ?: return@forEach
        val why = if (seed.sc == null) "Есть у тебя на телефоне: ${seed.artist}" else "Потому что слушаешь ${seed.artist}"
        safe { Sc.related(link) }.shuffled().take(7).forEach { posts += Post(why, it) }
    }
    if (store.nick.isNotBlank())
        safe { Sc.load(store.nick, Mode.LIKES).tracks }.shuffled().take(5).forEach { posts += Post("Из твоих лайков SoundCloud", it) }
    if (posts.isEmpty())
        safe { Sc.load("new music", Mode.SEARCH).tracks }.forEach { posts += Post("Для начала", it) }
    val heard = store.history.take(40).map { it.key }.toSet()
    return posts.distinctBy { it.track.key }
        .filter { it.track.key !in store.dislikes && it.track.key !in heard && store.taste(it.track.artist) > -3 }
        .ranked { store.taste(it.track.artist).coerceAtMost(10) + Math.random() * 9 }
}
