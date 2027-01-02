package planted

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import java.lang.reflect.Method // ForbiddenImport
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

public actual fun platform(name: String, twice: Boolean): String = name + twice

public actual val here: String = "desktop"

public actual typealias Moment = Instant

public actual class Reader {
    public actual fun read(from: String): String = File(from).readText()

    public fun twice(from: String): String = read(from = from) + read(from = from)
}

public fun blocking(method: Method) {
    runBlocking { delay(timeMillis = 1) } // ForbiddenMethodCall
    synchronized(lock = method) { println(message = method) }
}

@Synchronized
public fun oneByOne() {
    println(message = "KMP-01 speaks of commonMain only")
}

public fun clocks() {
    println(message = System.currentTimeMillis()) // ForbiddenMethodCall
    println(message = System.nanoTime()) // ForbiddenMethodCall
    println(message = Instant.now()) // ForbiddenMethodCall
    println(message = LocalDate.now()) // ForbiddenMethodCall
    println(message = LocalDateTime.now()) // ForbiddenMethodCall
    println(message = UUID.randomUUID()) // ForbiddenMethodCall
    println(message = Instant.ofEpochMilli(0))
    println(message = Math.random()) // ForbiddenMethodCall
    println(message = Math.abs(-1))
}
