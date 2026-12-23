package app.bacalah.core.network

import app.bacalah.core.AppInfo
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.accept
import io.ktor.client.request.header
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json

expect fun platformEngine(): HttpClientEngineFactory<*>

object HttpClientFactory {
    fun create(engine: HttpClientEngineFactory<*>, platform: String): HttpClient =
        HttpClient(engine) {
            expectSuccess = true
            install(ContentNegotiation) {
                json(MangaDexJson)
            }
            defaultRequest {
                url("https://api.mangadex.org/")
                header(HttpHeaders.UserAgent, AppInfo.userAgent(platform))
                accept(ContentType.Application.Json)
            }
        }

    /** The client for page images: no content negotiation, because a page is raw image bytes. */
    fun createImage(engine: HttpClientEngineFactory<*>, platform: String): HttpClient =
        HttpClient(engine) {
            expectSuccess = true
            defaultRequest {
                header(HttpHeaders.UserAgent, AppInfo.userAgent(platform))
            }
        }
}
