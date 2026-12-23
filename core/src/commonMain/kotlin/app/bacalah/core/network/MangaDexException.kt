package app.bacalah.core.network

/** Something that went wrong while asking MangaDex for something. */
sealed class MangaDexException(message: String?, cause: Throwable? = null) : Exception(message, cause) {
    /** The request never got an answer: no connection, a timeout, a broken response transport. */
    class Network(cause: Throwable?) : MangaDexException("Could not reach MangaDex", cause)

    /** MangaDex answered 429. [retryInSeconds] is the wait it asked for, or null when it did not say. */
    class Throttled(val retryInSeconds: Long?) : MangaDexException("MangaDex asked to slow down")

    /** MangaDex answered 404. [detail] says what is missing. */
    class NotFound(val detail: String) : MangaDexException("Not found: $detail")

    /** MangaDex rejected the request with a 4xx status other than 404 and 429. */
    class Client(val status: Int, val detail: String) : MangaDexException("HTTP $status: $detail")

    /** MangaDex failed with a 5xx status. */
    class Server(val status: Int, val detail: String) : MangaDexException("HTTP $status: $detail")

    /** The answer was not in a shape the app understands. */
    class Unexpected(val detail: String, cause: Throwable?) : MangaDexException(detail, cause)
}
