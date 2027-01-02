package knotary.feature.cookbook.presentation.counter

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class CounterWorkerTest {
    @Test
    fun `concurrent increments lose no update`() {
        val appScope = CoroutineScope(context = SupervisorJob())
        val worker = CounterWorker(appScope = appScope)
        val threads = 8
        val perThread = 1250
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        try {
            val futures =
                (0 until threads).map {
                    pool.submit {
                        start.await()
                        repeat(times = perThread) { worker.increment() }
                    }
                }
            start.countDown()
            futures.forEach { future -> future.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdown()
            appScope.cancel()
        }

        assertEquals(expected = threads * perThread, actual = worker.uiState.value.count)
    }
}
