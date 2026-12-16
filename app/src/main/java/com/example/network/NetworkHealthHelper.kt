package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * Provides mobile-resilient networking for Android devices:
 * - IPv4-prioritized DNS lookup (with 1x DNS retry) to avoid broken carrier IPv6 stalls.
 * - Automatic retry on transient socket/DNS failures.
 * - Accurate post-failure ConnectivityManager diagnostics without falsely blocking requests.
 */
object NetworkHealthHelper {

  object Ipv4FirstDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
      var lastError: UnknownHostException? = null
      for (attempt in 0..1) {
        try {
          val addresses = Dns.SYSTEM.lookup(hostname)
          if (addresses.size <= 1) return addresses
          val ipv4 = addresses.filterIsInstance<Inet4Address>()
          val others = addresses.filterNot { it is Inet4Address }
          return ipv4 + others
        } catch (e: UnknownHostException) {
          lastError = e
          if (attempt == 0) {
            try {
              Thread.sleep(150L)
            } catch (_: InterruptedException) {
              Thread.currentThread().interrupt()
              throw e
            }
          }
        }
      }
      throw lastError ?: UnknownHostException("Unable to resolve host $hostname")
    }
  }

  fun buildResilientOkHttpClient(
    connectTimeoutSeconds: Long = 25L,
    readTimeoutSeconds: Long = 90L,
    writeTimeoutSeconds: Long = 45L,
    callTimeoutSeconds: Long = 120L,
  ): OkHttpClient =
    OkHttpClient.Builder()
      .dns(Ipv4FirstDns)
      .retryOnConnectionFailure(true)
      .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
      .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
      .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
      .writeTimeout(writeTimeoutSeconds, TimeUnit.SECONDS)
      .callTimeout(callTimeoutSeconds, TimeUnit.SECONDS)
      .build()

  /**
   * Executes an OkHttp request with automatic retry on transient connection/DNS/socket errors.
   * Never swallows HTTP error responses; only retries when no HTTP response could be established.
   */
  fun executeWithTransientRetry(
    client: OkHttpClient,
    request: Request,
    maxAttempts: Int = 2,
    retryDelayMs: Long = 450L,
  ): Response {
    var attempt = 0
    var lastError: IOException? = null
    while (attempt < maxAttempts) {
      attempt++
      try {
        return client.newCall(request).execute()
      } catch (e: IOException) {
        lastError = e
        val canRetry = attempt < maxAttempts && isTransientNetworkError(e)
        if (!canRetry) throw e
        try {
          Thread.sleep(retryDelayMs)
        } catch (_: InterruptedException) {
          Thread.currentThread().interrupt()
          throw e
        }
      }
    }
    throw lastError ?: IOException("Network request failed.")
  }

  fun isTransientNetworkError(error: Throwable): Boolean {
    if (error is SSLException) return false
    val msg = error.message?.lowercase().orEmpty()
    if (msg.contains("canceled") || msg.contains("cancelled")) return false
    return error is UnknownHostException ||
      error is SocketTimeoutException ||
      error is ConnectException ||
      error is SocketException ||
      error is EOFException ||
      error is InterruptedIOException ||
      error is IOException
  }

  /**
   * Returns false only if Android ConnectivityManager is accessible and reports zero networks with
   * NET_CAPABILITY_INTERNET. Returns null if connectivity state cannot be determined.
   */
  @Suppress("DEPRECATION")
  fun hasActiveInternetInterface(context: Context?): Boolean? {
    if (context == null) return null
    return try {
      val cm =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
          ?: return null
      val active = cm.activeNetwork
      if (active != null) {
        val caps = cm.getNetworkCapabilities(active)
        if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
          return true
        }
      }
      @Suppress("DEPRECATION")
      val anyInternet =
        cm.allNetworks.any { net ->
          val caps = cm.getNetworkCapabilities(net)
          caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
      anyInternet
    } catch (_: Throwable) {
      null
    }
  }

  fun formatReadableNetworkError(
    error: Throwable,
    serviceName: String,
    hasInternetInterface: Boolean? = null,
  ): String {
    if (hasInternetInterface == false) {
      return "No internet connection detected on this device. Enable Wi-Fi or mobile data and try again."
    }
    return when (error) {
      is UnknownHostException ->
        "Network error: Unable to resolve $serviceName. Check your internet/DNS connection (or Private DNS/VPN) and retry."
      is SocketTimeoutException ->
        "Network timeout: $serviceName took too long to respond on your current connection. Please try again."
      is SSLException ->
        "Secure connection (SSL) to $serviceName failed. Check your device date/time or proxy settings."
      is ConnectException ->
        "Connection failed: Could not connect to $serviceName. Check your network and try again."
      is IOException ->
        "Network error reaching $serviceName: ${error.message?.takeUnless { it.contains("{") } ?: "Connection interrupted."}"
      else ->
        error.message?.takeUnless { it.contains("{") } ?: "Unexpected network error reaching $serviceName."
    }
  }
}
