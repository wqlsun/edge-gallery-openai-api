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

package com.google.ai.edge.gallery.api.service

import android.content.Context
import android.util.Log
import com.google.ai.edge.gallery.api.models.ChatMessage
import com.google.ai.edge.gallery.data.Model
import com.google.ai.edge.gallery.data.Task
import com.google.ai.edge.gallery.runtime.runtimeHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Service to handle LLM inference requests for the HTTP API.
 * Manages model initialization and provides OpenAI-compatible inference.
 */
@Singleton
class LlmInferenceService @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  companion object {
    private const val TAG = "LlmInferenceService"
    private const val DEFAULT_TIMEOUT_MS = 300000L // 5 minutes
  }

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var activeModel: Model? = null
  private var activeModelJob: Job? = null
  private val modelLock = Object()
  
  // Store reference to tasks - will be set by ModelManagerViewModel or other component
  private var availableTasks: List<Task> = emptyList()

  /**
   * Set the available tasks for model lookup
   */
  fun setTasks(tasks: List<Task>) {
    synchronized(modelLock) {
      availableTasks = tasks
    }
  }

  /**
   * Initialize a model for inference
   */
  suspend fun initializeModel(modelName: String): Result<Model> {
    return try {
      synchronized(modelLock) {
        // Check if already initialized
        if (activeModel?.name == modelName && activeModel?.instance != null) {
          Log.d(TAG, "Model $modelName already initialized")
          return Result.success(activeModel!!)
        }

        // Clean up existing model if different
        activeModel?.let { cleanupModel(it) }
      }

      // Find the model
      val model = findModel(modelName)
        ?: return Result.failure(IllegalArgumentException("Model not found: $modelName. Please ensure the model is downloaded."))

      // Initialize the model
      val initChannel = Channel<String>(Channel.BUFFERED)
      
      withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
        model.runtimeHelper.initialize(
          context = context,
          model = model,
          supportImage = model.llmSupportImage,
          supportAudio = model.llmSupportAudio,
          onDone = { errorMessage ->
            serviceScope.launch {
              initChannel.send(errorMessage)
            }
          },
          coroutineScope = serviceScope,
        )

        val errorMessage = initChannel.receive()
        if (errorMessage.isNotEmpty()) {
          return@withTimeoutOrNull Result.failure<Model>(Exception("Model initialization failed: $errorMessage"))
        }

        // Wait for instance to be ready
        var waitCount = 0
        while (model.instance == null && waitCount < 100) {
          kotlinx.coroutines.delay(100)
          waitCount++
        }

        if (model.instance == null) {
          return@withTimeoutOrNull Result.failure<Model>(Exception("Model initialization timeout"))
        }

        synchronized(modelLock) {
          activeModel = model
        }
        Result.success(model)
      } ?: Result.failure(Exception("Model initialization timeout"))

    } catch (e: Exception) {
      Log.e(TAG, "Failed to initialize model", e)
      Result.failure(e)
    }
  }

  /**
   * Run inference with streaming response
   */
  suspend fun streamInference(
    model: Model,
    messages: List<ChatMessage>,
    onToken: (String) -> Unit,
    onThinking: ((String) -> Unit)? = null,
    onError: (String) -> Unit,
    onDone: () -> Unit,
  ) {
    try {
      // Convert messages to prompt
      val prompt = messagesToPrompt(messages)
      
      val tokenChannel = Channel<String>(Channel.BUFFERED)
      val thinkingChannel = Channel<String?>(Channel.BUFFERED)
      val doneChannel = Channel<Boolean>(Channel.BUFFERED)
      val errorChannel = Channel<String?>(Channel.BUFFERED)

      model.runtimeHelper.runInference(
        model = model,
        input = prompt,
        resultListener = { partialResult, done, partialThinkingResult ->
          serviceScope.launch {
            tokenChannel.send(partialResult)
            thinkingChannel.send(partialThinkingResult)
            doneChannel.send(done)
          }
        },
        cleanUpListener = {
          serviceScope.launch {
            doneChannel.send(true)
          }
        },
        onError = { message ->
          serviceScope.launch {
            errorChannel.send(message)
          }
        },
        coroutineScope = serviceScope,
      )

      // Collect results
      var isDone = false
      while (!isDone) {
        val done = withTimeoutOrNull(5000) { doneChannel.receive() } ?: false
        val token = withTimeoutOrNull(100) { tokenChannel.receive() }
        val thinking = withTimeoutOrNull(100) { thinkingChannel.receive() }
        val error = withTimeoutOrNull(100) { errorChannel.receive() }

        error?.let {
          onError(it)
          isDone = true
          continue
        }

        thinking?.let {
          onThinking?.invoke(it)
        }

        token?.let {
          if (it.isNotEmpty()) {
            onToken(it)
          }
        }

        if (done) {
          isDone = true
        }
      }

      onDone()

    } catch (e: Exception) {
      Log.e(TAG, "Inference failed", e)
      onError(e.message ?: "Unknown error")
    }
  }

  /**
   * Run inference without streaming (for non-streaming requests)
   */
  suspend fun inference(
    model: Model,
    messages: List<ChatMessage>,
  ): Result<String> {
    val resultBuilder = StringBuilder()
    var errorMessage: String? = null
    val doneChannel = Channel<Boolean>(Channel.BUFFERED)

    streamInference(
      model = model,
      messages = messages,
      onToken = { token ->
        resultBuilder.append(token)
      },
      onError = { error ->
        errorMessage = error
      },
      onDone = {
        serviceScope.launch {
          doneChannel.send(true)
        }
      }
    )

    // Wait for completion
    withTimeoutOrNull(DEFAULT_TIMEOUT_MS) {
      doneChannel.receive()
    }

    return errorMessage?.let { 
      Result.failure(Exception(it)) 
    } ?: Result.success(resultBuilder.toString())
  }

  /**
   * Get list of available models
   */
  fun getAvailableModels(): List<Model> {
    val models = mutableListOf<Model>()
    
    synchronized(modelLock) {
      availableTasks.forEach { task ->
        task.models.forEach { model ->
          if (model.isLlm) {
            models.add(model)
          }
        }
      }
    }
    
    return models.distinctBy { it.name }
  }

  /**
   * Clean up resources
   */
  fun cleanup() {
    synchronized(modelLock) {
      activeModel?.let { model ->
        cleanupModel(model)
      }
      activeModel = null
    }
    activeModelJob?.cancel()
  }

  private fun cleanupModel(model: Model) {
    try {
      model.runtimeHelper.cleanUp(model) {}
    } catch (e: Exception) {
      Log.e(TAG, "Failed to cleanup model", e)
    }
  }

  private fun findModel(modelName: String): Model? {
    val tasks = synchronized(modelLock) { availableTasks }
    
    // Try exact match first
    for (task in tasks) {
      task.models.find { it.name == modelName }?.let { return it }
    }
    
    // Try normalized name match
    val normalizedSearch = modelName.replace(Regex("[^a-zA-Z0-9]"), "_")
    for (task in tasks) {
      task.models.find { it.normalizedName == normalizedSearch }?.let { return it }
    }
    
    // Try partial match
    for (task in tasks) {
      task.models.find { 
        it.isLlm && (it.name.contains(modelName, ignoreCase = true) || 
        modelName.contains(it.name, ignoreCase = true))
      }?.let { return it }
    }
    
    // Return first available LLM model as fallback
    for (task in tasks) {
      task.models.find { it.isLlm }?.let { return it }
    }
    
    return null
  }

  private fun messagesToPrompt(messages: List<ChatMessage>): String {
    // Simple conversion - concatenate user messages
    // More sophisticated templates can be added based on model requirements
    return messages
      .filter { it.role == "user" || it.role == "system" }
      .joinToString("\n\n") { message ->
        when (message.role) {
          "system" -> "System: ${message.content}"
          "user" -> message.content
          else -> message.content
        }
      }
  }
}
