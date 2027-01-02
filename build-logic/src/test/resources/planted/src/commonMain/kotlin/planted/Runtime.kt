package planted

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

public fun now(clock: Clock): Instant {
    println(message = clock.now())
    return Clock.System.now() // ForbiddenMethodCall
}

@OptIn(ExperimentalUuidApi::class)
public fun id(): Uuid {
    println(message = Uuid.parse(uuidString = ""))
    return Uuid.random() // ForbiddenMethodCall
}

public fun dice(random: Random, sides: List<Int>) {
    println(message = random.nextInt(until = 1))
    println(message = sides.shuffled(random = random))
    println(message = Random.nextInt(until = 1)) // ForbiddenMethodCall
    println(message = Random.Default.nextInt()) // ForbiddenMethodCall
    println(message = Random.nextLong()) // ForbiddenMethodCall
    println(message = Random.nextBoolean()) // ForbiddenMethodCall
    println(message = Random.nextDouble()) // ForbiddenMethodCall
    println(message = Random.nextFloat()) // ForbiddenMethodCall
    println(message = Random.nextBytes(size = 1)) // ForbiddenMethodCall
    println(message = Random.nextBits(bitCount = 1)) // ForbiddenMethodCall
}

public fun unseeded(sides: MutableList<Int>, dice: IntArray, random: Random) {
    println(message = sides.shuffled()) // UnseededRandom
    println(message = sides.random()) // UnseededRandom
    println(message = dice.random()) // UnseededRandom
    println(message = dice.randomOrNull()) // UnseededRandom
    println(message = (1..6).random()) // UnseededRandom
    println(message = "abc".random()) // UnseededRandom
    sides.shuffle() // UnseededRandom
    sides.shuffle(random = random)
    println(message = (1..6).random(random = random))
    println(message = Dice(top = 4).random())
}

private class Dice(val top: Int) {
    fun random(): Int = top
}

@Synchronized // ForbiddenAnnotation
public fun oneByOneInCommon(lock: Any) {
    synchronized(lock = lock) { println(message = lock) } // ForbiddenMethodCall/commonMain
}

public fun global(scope: CoroutineScope) {
    GlobalScope.launch { delay(timeMillis = 1) } // GlobalCoroutineUsage
    scope.launch { delay(timeMillis = 1) }
}

public suspend fun dispatch(on: CoroutineDispatcher) {
    withContext(context = Dispatchers.Default) { delay(timeMillis = 1) } // InjectDispatcher
    withContext(context = on) { delay(timeMillis = 1) }
}

public suspend fun cancellation() {
    runCatching { delay(timeMillis = 1) } // SuspendFunSwallowedCancellation
    runCatching { println(message = 1) }
}

public fun catching(number: String) {
    try {
        println(message = number.toInt())
    } catch (e: Exception) { // TooGenericExceptionCaught
        println(message = e)
    }
    try {
        println(message = number.toInt())
    } catch (e: IllegalStateException) { // SwallowedException
        println(message = "no number")
    }
    try {
        println(message = number.toInt())
    } catch (e: IllegalStateException) {
        throw e // RethrowCaughtException
    }
    try {
        println(message = number.toInt())
    } catch (_: IllegalStateException) {} // EmptyCatchBlock
    try {
        println(message = number.toInt())
    } catch (e: CancellationException) {
        println(message = e)
    }
}
