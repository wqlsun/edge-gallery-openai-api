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

package com.google.ai.edge.gallery

import android.app.Application
import android.net.wifi.WifiManager
import android.text.format.Formatter
import android.util.Log
import com.google.ai.edge.gallery.api.HttpServerManager
import com.google.ai.edge.gallery.data.DataStoreRepository
import com.google.ai.edge.gallery.ui.theme.ThemeSettings
import com.google.firebase.FirebaseApp
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class GalleryApplication : Application() {

  @Inject lateinit var dataStoreRepository: DataStoreRepository
  @Inject lateinit var httpServerManager: HttpServerManager

  companion object {
    private const val TAG = "GalleryApplication"
    const val HTTP_SERVER_PORT = 8080
  }

  override fun onCreate() {
    super.onCreate()

    // Load saved theme.
    ThemeSettings.themeOverride.value = dataStoreRepository.readTheme()

    FirebaseApp.initializeApp(this)

    // Start HTTP API server for OpenAI-compatible endpoints
    startHttpServer()
  }

  private fun startHttpServer() {
    try {
      httpServerManager.start(port = HTTP_SERVER_PORT)
      val ipAddress = getLocalIpAddress()
      Log.i(TAG, "HTTP Server started successfully")
      Log.i(TAG, "Local API URL: http://$ipAddress:$HTTP_SERVER_PORT")
      Log.i(TAG, "OpenAI-compatible endpoints:")
      Log.i(TAG, "  - GET  http://$ipAddress:$HTTP_SERVER_PORT/v1/models")
      Log.i(TAG, "  - POST http://$ipAddress:$HTTP_SERVER_PORT/v1/chat/completions")
    } catch (e: Exception) {
      Log.e(TAG, "Failed to start HTTP server", e)
    }
  }

  /**
   * Get the local IP address for LAN access
   */
  fun getLocalIpAddress(): String {
    return try {
      val wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
      val ipInt = wifiManager.connectionInfo.ipAddress
      Formatter.formatIpAddress(ipInt)
    } catch (e: Exception) {
      Log.w(TAG, "Failed to get local IP address", e)
      "localhost"
    }
  }

  override fun onTerminate() {
    super.onTerminate()
    httpServerManager.stop()
  }
}
