package app.bacalah.core.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.fail
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class RequestSchedulerTest {
    @Test fun allows_burst_then_one_request_every_two_seconds() {
        runTest {
            val scheduler = RequestScheduler()
            var completed = 0
            repeat(6) { launch { scheduler.run { }; completed++ } }

            runCurrent()
            assertEquals(4, completed)

            advanceTimeBy(1999)
            runCurrent()
            assertEquals(4, completed)

            advanceTimeBy(1)
            runCurrent()
            assertEquals(5, completed)

            advanceTimeBy(1999)
            runCurrent()
            assertEquals(5, completed)

            advanceTimeBy(1)
            runCurrent()
            assertEquals(6, completed)
        }
    }

    @Test fun throttled_request_waits_for_retry_in_then_succeeds() {
        runTest {
            val scheduler = RequestScheduler()
            val attempts = mutableListOf<Int>()

            val result = scheduler.run { attempt ->
                attempts += attempt
                if (attempt == 0) throw MangaDexException.Throttled(5)
                "ok"
            }

            assertEquals("ok", result)
            assertEquals(listOf(0, 1), attempts)
            assertEquals(5000, currentTime)
        }
    }

    @Test fun network_error_is_retried_twice_with_backoff_then_rethrown() {
        runTest {
            val scheduler = RequestScheduler()
            val attempts = mutableListOf<Int>()
            var failure: MangaDexException? = null
            launch {
                failure = failsWith<MangaDexException.Network> {
                    scheduler.run { attempt ->
                        attempts += attempt
                        throw MangaDexException.Network(null)
                    }
                }
            }

            runCurrent()
            assertEquals(listOf(0), attempts)

            advanceTimeBy(1000)
            runCurrent()
            assertEquals(listOf(0, 1), attempts)

            advanceTimeBy(1999)
            runCurrent()
            assertEquals(listOf(0, 1), attempts)

            advanceTimeBy(1)
            runCurrent()
            assertEquals(listOf(0, 1, 2), attempts)
            assertIs<MangaDexException.Network>(failure)
            assertEquals(3000, currentTime)
        }
    }

    @Test fun server_error_is_retried_but_client_error_is_not() {
        runTest {
            val scheduler = RequestScheduler()
            val attempts = mutableListOf<Int>()

            val result = scheduler.run { attempt ->
                attempts += attempt
                if (attempt == 0) throw MangaDexException.Server(503, "unavailable")
                "ok"
            }
            assertEquals("ok", result)
            assertEquals(listOf(0, 1), attempts)
            assertEquals(1000, currentTime)

            val client = failsWith<MangaDexException.Client> {
                scheduler.run { attempt ->
                    attempts += attempt
                    throw MangaDexException.Client(400, "bad request")
                }
            }
            assertEquals(400, client.status)
            assertEquals(listOf(0, 1, 0), attempts)
            assertEquals(1000, currentTime)
        }
    }

    @Test fun same_key_shares_one_in_flight_request() {
        runTest {
            val scheduler = RequestScheduler()
            var calls = 0
            val gate = CompletableDeferred<Unit>()
            val results = mutableListOf<Int>()
            launch { results += scheduler.run(key = "manga/1") { calls++; gate.await(); 1 } }
            launch { results += scheduler.run(key = "manga/1") { calls++; 2 } }

            runCurrent()
            assertEquals(1, calls)

            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf(1, 1), results)
        }
    }

    @Test fun same_key_waiter_starts_its_own_request_when_the_first_caller_is_cancelled() {
        runTest {
            val scheduler = RequestScheduler()
            var calls = 0
            val gate = CompletableDeferred<Unit>()
            val first = launch { scheduler.run(key = "manga/1") { calls++; gate.await() } }
            var second: Int? = null
            launch { second = scheduler.run(key = "manga/1") { calls++; 7 } }

            runCurrent()
            first.cancel()
            runCurrent()

            assertEquals(2, calls)
            assertEquals(7, second)
        }
    }

    private suspend inline fun <reified T : Throwable> failsWith(block: suspend () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName} but got $e", e)
        }
        fail("Expected ${T::class.simpleName} but the call succeeded")
    }
}
