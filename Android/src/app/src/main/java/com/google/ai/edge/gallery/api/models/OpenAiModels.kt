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

package com.google.ai.edge.gallery.api.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * OpenAI compatible chat completion request
 */
@Serializable
data class ChatCompletionRequest(
  val model: String = "default",
  val messages: List<ChatMessage>,
  val stream: Boolean = false,
  val temperature: Double? = null,
  val topP: Double? = null,
  @SerialName("top_p")
  val topPAlt: Double? = null,
  @SerialName("max_tokens")
  val maxTokens: Int? = null,
  @SerialName("max_completion_tokens")
  val maxCompletionTokens: Int? = null,
)

/**
 * Chat message in OpenAI format
 */
@Serializable
data class ChatMessage(
  val role: String, // system, user, assistant
  val content: String,
)

/**
 * OpenAI compatible chat completion response (non-streaming)
 */
@Serializable
data class ChatCompletionResponse(
  val id: String,
  val `object`: String = "chat.completion",
  val created: Long,
  val model: String,
  val choices: List<Choice>,
  val usage: Usage? = null,
)

/**
 * OpenAI compatible streaming chat completion response chunk
 */
@Serializable
data class ChatCompletionChunk(
  val id: String,
  val `object`: String = "chat.completion.chunk",
  val created: Long,
  val model: String,
  val choices: List<ChunkChoice>,
)

@Serializable
data class Choice(
  val index: Int = 0,
  val message: Message,
  @SerialName("finish_reason")
  val finishReason: String? = null,
)

@Serializable
data class Message(
  val role: String = "assistant",
  val content: String,
)

@Serializable
data class ChunkChoice(
  val index: Int = 0,
  val delta: Delta,
  @SerialName("finish_reason")
  val finishReason: String? = null,
)

@Serializable
data class Delta(
  val role: String? = null,
  val content: String? = null,
)

@Serializable
data class Usage(
  @SerialName("prompt_tokens")
  val promptTokens: Int = 0,
  @SerialName("completion_tokens")
  val completionTokens: Int = 0,
  @SerialName("total_tokens")
  val totalTokens: Int = 0,
)

/**
 * Model information for /v1/models endpoint
 */
@Serializable
data class ModelsResponse(
  val `object`: String = "list",
  val data: List<ModelInfo>,
)

@Serializable
data class ModelInfo(
  val id: String,
  val `object`: String = "model",
  val created: Long,
  @SerialName("owned_by")
  val ownedBy: String = "gallery",
)

/**
 * Error response
 */
@Serializable
data class ErrorResponse(
  val error: ErrorDetail,
)

@Serializable
data class ErrorDetail(
  val message: String,
  val type: String = "invalid_request_error",
  val code: String? = null,
)
