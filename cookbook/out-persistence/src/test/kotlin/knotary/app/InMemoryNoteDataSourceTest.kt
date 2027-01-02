package knotary.app

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class InMemoryNoteDataSourceTest {
    @Test
    fun `concurrent upserts lose no note`() {
        val dataSource = InMemoryNoteDataSource()
        val threads = 8
        val perThread = 1250
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        try {
            val futures =
                (0 until threads).map { thread ->
                    pool.submit {
                        start.await()
                        repeat(times = perThread) { index ->
                            val id = "$thread-$index"
                            dataSource.upsert(note = NoteRecord(id = id, title = id))
                        }
                    }
                }
            start.countDown()
            futures.forEach { future -> future.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdown()
        }

        val notes = runBlocking { dataSource.observeAll().first() }
        assertEquals(expected = threads * perThread, actual = notes.size)
    }
}
