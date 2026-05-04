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

package com.google.ai.edge.gallery.api.routes

import android.util.Log
import com.google.ai.edge.gallery.api.models.ChatCompletionChunk
import com.google.ai.edge.gallery.api.models.ChatCompletionRequest
import com.google.ai.edge.gallery.api.models.ChatCompletionResponse
import com.google.ai.edge.gallery.api.models.Choice
import com.google.ai.edge.gallery.api.models.ChunkChoice
import com.google.ai.edge.gallery.api.models.Delta
import com.google.ai.edge.gallery.api.models.ErrorDetail
import com.google.ai.edge.gallery.api.models.ErrorResponse
import com.google.ai.edge.gallery.api.models.Message
import com.google.ai.edge.gallery.api.models.ModelInfo
import com.google.ai.edge.gallery.api.models.ModelsResponse
import com.google.ai.edge.gallery.api.models.Usage
import com.google.ai.edge.gallery.api.service.LlmInferenceService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondTextWriter
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val TAG = "OpenAiRoutes"

/**
 * Configure OpenAI compatible routes
 */
fun Route.openAiRoutes(inferenceService: LlmInferenceService) {
  route("/v1") {
    
    // GET /v1/models - List available models
    get("/models") {
      try {
        val models = inferenceService.getAvailableModels()
        val modelInfos = models.map { model ->
          ModelInfo(
            id = model.name,
            created = System.currentTimeMillis() / 1000,
            ownedBy = "gallery",
          )
        }
        
        call.respond(ModelsResponse(data = modelInfos))
      } catch (e: Exception) {
        Log.e(TAG, "Failed to list models", e)
        call.respondError("Failed to list models: ${e.message}", HttpStatusCode.InternalServerError)
      }
    }

    // POST /v1/chat/completions - Chat completion
    post("/chat/completions") {
      try {
        val request = call.receive<ChatCompletionRequest>()
        
        if (request.messages.isEmpty()) {
          call.respondError("Messages cannot be empty")
          return@post
        }

        // Initialize model
        val modelResult = inferenceService.initializeModel(request.model)
        if (modelResult.isFailure) {
          call.respondError(
            "Failed to initialize model: ${modelResult.exceptionOrNull()?.message}",
            HttpStatusCode.InternalServerError
          )
          return@post
        }
        
        val model = modelResult.getOrThrow()
        val modelName = model.name
        val requestId = "chatcmpl-${UUID.randomUUID().toString().take(8)}"
        val created = System.currentTimeMillis() / 1000

        if (request.stream) {
          // Streaming response
          handleStreamingResponse(call, inferenceService, model, requestId, modelName, created, request)
        } else {
          // Non-streaming response
          handleNonStreamingResponse(call, inferenceService, model, requestId, modelName, created, request)
        }

      } catch (e: Exception) {
        Log.e(TAG, "Chat completion failed", e)
        call.respondError("Chat completion failed: ${e.message}", HttpStatusCode.InternalServerError)
      }
    }
  }
}

/**
 * Handle streaming chat completion response
 */
private suspend fun handleStreamingResponse(
  call: ApplicationCall,
  inferenceService: LlmInferenceService,
  model: com.google.ai.edge.gallery.data.Model,
  requestId: String,
  modelName: String,
  created: Long,
  request: ChatCompletionRequest,
) {
  val json = Json { ignoreUnknownKeys = true }
  
  call.respondTextWriter(
    contentType = io.ktor.http.ContentType.Text.EventStream,
    status = HttpStatusCode.OK
  ) {
    val tokenBuilder = StringBuilder()
    var tokenCount = 0
    val doneChannel = kotlinx.coroutines.channels.Channel<Boolean>(kotlinx.coroutines.channels.Channel.BUFFERED)
    var hasError = false
    var errorMessage: String? = null

    // Send role first
    val roleChunk = ChatCompletionChunk(
      id = requestId,
      created = created,
      model = modelName,
      choices = listOf(
        ChunkChoice(
          delta = Delta(role = "assistant"),
        )
      )
    )
    write("data: ${json.encodeToString(roleChunk)}\n\n")
    flush()

    // Start inference
    inferenceService.streamInference(
      model = model,
      messages = request.messages,
      onToken = { token ->
        tokenBuilder.append(token)
        tokenCount++
        
        // Send token as chunk
        val chunk = ChatCompletionChunk(
          id = requestId,
          created = created,
          model = modelName,
          choices = listOf(
            ChunkChoice(
              delta = Delta(content = token),
            )
          )
        )
        
        // Use runBlocking to write to the stream
        kotlinx.coroutines.runBlocking {
          write("data: ${json.encodeToString(chunk)}\n\n")
          flush()
        }
      },
      onThinking = { thinking ->
        // Optional: could send thinking tokens separately if needed
        Log.d(TAG, "Thinking: $thinking")
      },
      onError = { error ->
        hasError = true
        errorMessage = error
        kotlinx.coroutines.runBlocking {
          doneChannel.send(true)
        }
      },
      onDone = {
        kotlinx.coroutines.runBlocking {
          doneChannel.send(true)
        }
      }
    )

    // Wait for completion
    doneChannel.receive()

    if (hasError) {
      val errorChunk = ChatCompletionChunk(
        id = requestId,
        created = created,
        model = modelName,
        choices = listOf(
          ChunkChoice(
            delta = Delta(content = "\n[Error: $errorMessage]"),
          )
        )
      )
      write("data: ${json.encodeToString(errorChunk)}\n\n")
      flush()
    }

    // Send final chunk with finish_reason
    val finalChunk = ChatCompletionChunk(
      id = requestId,
      created = created,
      model = modelName,
      choices = listOf(
        ChunkChoice(
          delta = Delta(),
          finishReason = "stop"
        )
      )
    )
    write("data: ${json.encodeToString(finalChunk)}\n\n")
    write("data: [DONE]\n\n")
    flush()
  }
}

/**
 * Handle non-streaming chat completion response
 */
private suspend fun handleNonStreamingResponse(
  call: ApplicationCall,
  inferenceService: LlmInferenceService,
  model: com.google.ai.edge.gallery.data.Model,
  requestId: String,
  modelName: String,
  created: Long,
  request: ChatCompletionRequest,
) {
  val resultBuilder = StringBuilder()
  val doneChannel = kotlinx.coroutines.channels.Channel<Boolean>(kotlinx.coroutines.channels.Channel.BUFFERED)
  var errorMessage: String? = null

  inferenceService.streamInference(
    model = model,
    messages = request.messages,
    onToken = { token ->
      resultBuilder.append(token)
    },
    onError = { error ->
      errorMessage = error
      kotlinx.coroutines.runBlocking {
        doneChannel.send(true)
      }
    },
    onDone = {
      kotlinx.coroutines.runBlocking {
        doneChannel.send(true)
      }
    }
  )

  // Wait for completion with timeout
  kotlinx.coroutines.withTimeoutOrNull(300000) {
    doneChannel.receive()
  }

  if (errorMessage != null) {
    call.respondError("Inference error: $errorMessage", HttpStatusCode.InternalServerError)
    return
  }

  val content = resultBuilder.toString()
  val promptTokens = request.messages.sumOf { it.content.split(" ").size }
  val completionTokens = content.split(" ").size

  val response = ChatCompletionResponse(
    id = requestId,
    created = created,
    model = modelName,
    choices = listOf(
      Choice(
        message = Message(
          role = "assistant",
          content = content
        ),
        finishReason = "stop"
      )
    ),
    usage = Usage(
      promptTokens = promptTokens,
      completionTokens = completionTokens,
      totalTokens = promptTokens + completionTokens
    )
  )

  call.respond(response)
}

/**
 * Respond with an error in OpenAI format
 */
private suspend fun ApplicationCall.respondError(
  message: String,
  status: HttpStatusCode = HttpStatusCode.BadRequest,
) {
  respond(
    status = status,
    ErrorResponse(
      error = ErrorDetail(
        message = message,
        type = "invalid_request_error",
      )
    )
  )
}
