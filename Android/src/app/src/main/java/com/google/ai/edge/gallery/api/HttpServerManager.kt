/*
 * Copyright 2025 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.ai.edge.gallery.api

import android.util.Log
import com.google.ai.edge.gallery.api.routes.openAiRoutes
import com.google.ai.edge.gallery.api.service.LlmInferenceService
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.routing.routing
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json

/**
 * Manages the embedded HTTP server for OpenAI-compatible API
 */
@Singleton
class HttpServerManager @Inject constructor(
  private val inferenceService: LlmInferenceService,
) {
  companion object {
    private const val TAG = "HttpServerManager"
    const val DEFAULT_PORT = 8080
    const val DEFAULT_HOST = "0.0.0.0"
  }

  private var server: NettyApplicationEngine? = null

  /**
   * Start the HTTP server
   * @param host The host to bind to (default: 0.0.0.0 for LAN access)
   * @param port The port to listen on (default: 8080)
   */
  fun start(host: String = DEFAULT_HOST, port: Int = DEFAULT_PORT) {
    if (server != null) {
      Log.w(TAG, "Server already running")
      return
    }

    try {
      server = embeddedServer(Netty, host = host, port = port) {
        // Install JSON content negotiation
        install(ContentNegotiation) {
          json(Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            isLenient = true
          })
        }

        // Install CORS for web client access
        install(CORS) {
          anyHost()
          allowMethod(HttpMethod.Options)
          allowMethod(HttpMethod.Get)
          allowMethod(HttpMethod.Post)
          allowHeader(HttpHeaders.ContentType)
          allowHeader(HttpHeaders.Authorization)
        }

        // Configure routing
        routing {
          openAiRoutes(inferenceService)
        }
      }.start(wait = false)

      Log.i(TAG, "HTTP Server started on http://$host:$port")
    } catch (e: Exception) {
      Log.e(TAG, "Failed to start HTTP server", e)
      throw e
    }
  }

  /**
   * Stop the HTTP server
   */
  fun stop() {
    try {
      server?.stop(1000, 5000)
      server = null
      inferenceService.cleanup()
      Log.i(TAG, "HTTP Server stopped")
    } catch (e: Exception) {
      Log.e(TAG, "Error stopping HTTP server", e)
    }
  }

  /**
   * Check if server is running
   */
  fun isRunning(): Boolean = server != null

  /**
   * Get the server URL
   */
  fun getServerUrl(): String {
    return "http://$DEFAULT_HOST:$DEFAULT_PORT"
  }
}
