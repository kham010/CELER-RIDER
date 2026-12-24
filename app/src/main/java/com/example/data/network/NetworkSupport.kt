package com.example.data.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class NetworkErrorReason {
    OFFLINE,
    TIMEOUT,
    HTTP_ERROR,
    IO_ERROR,
    DECODE_ERROR
}

sealed interface NetworkFetchResult<out T> {
    data class Success<T>(val data: T) : NetworkFetchResult<T>
    data class Failure(
        val reason: NetworkErrorReason,
        val httpCode: Int? = null,
        val retryable: Boolean = true,
        val message: String? = null
    ) : NetworkFetchResult<Nothing>
}

interface ConnectivityObserver {
    val isOnline: StateFlow<Boolean>
    fun refresh(): Boolean
    fun release()
}

class AndroidConnectivityObserver(context: Context) : ConnectivityObserver {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isOnline = MutableStateFlow(evaluateCurrentConnectivity())
    override val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private var callbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refresh()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            _isOnline.value = hasInternetAccess(networkCapabilities)
        }

        override fun onLost(network: Network) {
            val active = runCatching { connectivityManager?.activeNetwork }.getOrNull()
            if (active == null || active == network) {
                _isOnline.value = false
            } else {
                refresh()
            }
        }

        override fun onUnavailable() {
            _isOnline.value = false
        }
    }

    init {
        val manager = connectivityManager
        if (manager != null) {
            try {
                manager.registerDefaultNetworkCallback(networkCallback)
                callbackRegistered = true
            } catch (_: SecurityException) {
                callbackRegistered = false
            } catch (_: RuntimeException) {
                callbackRegistered = false
            }
        }
    }

    override fun refresh(): Boolean {
        val current = evaluateCurrentConnectivity()
        _isOnline.value = current
        return current
    }

    override fun release() {
        if (callbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
            callbackRegistered = false
        }
    }

    private fun evaluateCurrentConnectivity(): Boolean {
        val manager = connectivityManager ?: return false
        return try {
            val active = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(active) ?: return false
            hasInternetAccess(capabilities)
        } catch (_: SecurityException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    internal fun hasInternetAccess(capabilities: NetworkCapabilities): Boolean {
        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isCaptivePortal = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        return hasInternet && isValidated && !isCaptivePortal
    }
}

object SafeHttpBitmapFetcher {
    fun fetchImageBitmap(
        urlString: String,
        isOnline: Boolean = true,
        connectTimeoutMs: Int = 5000,
        readTimeoutMs: Int = 7000
    ): NetworkFetchResult<ImageBitmap> {
        return when (val result = fetchBitmap(urlString, isOnline, connectTimeoutMs, readTimeoutMs)) {
            is NetworkFetchResult.Success -> NetworkFetchResult.Success(result.data.asImageBitmap())
            is NetworkFetchResult.Failure -> result
        }
    }

    fun fetchBitmap(
        urlString: String,
        isOnline: Boolean = true,
        connectTimeoutMs: Int = 5000,
        readTimeoutMs: Int = 7000
    ): NetworkFetchResult<Bitmap> {
        if (!isOnline) {
            return NetworkFetchResult.Failure(
                reason = NetworkErrorReason.OFFLINE,
                retryable = true,
                message = "Device offline"
            )
        }
        if (!urlString.startsWith("https://", ignoreCase = true)) {
            return NetworkFetchResult.Failure(
                reason = NetworkErrorReason.IO_ERROR,
                retryable = false,
                message = "HTTPS URL required"
            )
        }

        var redirectsRemaining = 5
        var conn: HttpURLConnection? = null
        try {
            var currentUrl = URL(urlString)
            while (true) {
                if (!currentUrl.protocol.equals("https", ignoreCase = true)) {
                    return NetworkFetchResult.Failure(
                        reason = NetworkErrorReason.IO_ERROR,
                        retryable = false,
                        message = "HTTPS URL required"
                    )
                }
                conn?.disconnect()
                conn = (currentUrl.openConnection() as? HttpURLConnection)
                    ?: return NetworkFetchResult.Failure(
                        reason = NetworkErrorReason.IO_ERROR,
                        retryable = false,
                        message = "Invalid HTTP connection"
                    )
                conn.apply {
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    // Handle redirects manually to block HTTPS -> HTTP downgrade.
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "AwidegDeliveryAndroid/1.0 (https://awideg.ma)")
                    setRequestProperty("Accept", "image/png,image/jpeg,image/webp,image/*")
                }
                val code = conn.responseCode
                if (code in setOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                    if (location.isNullOrBlank() || redirectsRemaining <= 0) {
                        return NetworkFetchResult.Failure(
                            reason = NetworkErrorReason.HTTP_ERROR,
                            httpCode = code,
                            retryable = false,
                            message = "HTTP $code redirect rejected"
                        )
                    }
                    val nextUrl = URL(currentUrl, location)
                    if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                        return NetworkFetchResult.Failure(
                            reason = NetworkErrorReason.IO_ERROR,
                            retryable = false,
                            message = "HTTPS redirect required"
                        )
                    }
                    currentUrl = nextUrl
                    redirectsRemaining -= 1
                    continue
                }
                if (code !in 200..299) {
                    val retryable = code == 408 || code == 429 || code >= 500
                    return NetworkFetchResult.Failure(
                        reason = NetworkErrorReason.HTTP_ERROR,
                        httpCode = code,
                        retryable = retryable,
                        message = "HTTP $code"
                    )
                }
                val bmp = conn.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
                return if (bmp == null || bmp.width <= 0 || bmp.height <= 0) {
                    NetworkFetchResult.Failure(
                        reason = NetworkErrorReason.DECODE_ERROR,
                        retryable = false,
                        message = "Failed to decode image stream"
                    )
                } else {
                    NetworkFetchResult.Success(bmp)
                }
            }
        } catch (e: SocketTimeoutException) {
            return NetworkFetchResult.Failure(
                reason = NetworkErrorReason.TIMEOUT,
                retryable = true,
                message = e.message
            )
        } catch (e: UnknownHostException) {
            return NetworkFetchResult.Failure(
                reason = NetworkErrorReason.IO_ERROR,
                retryable = true,
                message = e.message
            )
        } catch (e: IOException) {
            return NetworkFetchResult.Failure(
                reason = NetworkErrorReason.IO_ERROR,
                retryable = true,
                message = e.message
            )
        } catch (e: SecurityException) {
            return NetworkFetchResult.Failure(
                reason = NetworkErrorReason.IO_ERROR,
                retryable = false,
                message = e.message
            )
        } catch (e: IllegalArgumentException) {
            return NetworkFetchResult.Failure(
                reason = NetworkErrorReason.IO_ERROR,
                retryable = false,
                message = e.message
            )
        } catch (e: OutOfMemoryError) {
            return NetworkFetchResult.Failure(
                reason = NetworkErrorReason.DECODE_ERROR,
                retryable = false,
                message = e.message
            )
        } finally {
            runCatching { conn?.disconnect() }
        }
    }
}

/**
 * Bounded, cache-backed remote image loader that short-circuits while offline,
 * avoids retry storms, and lets UI fall back cleanly to bundled drawable assets.
 */
class RemoteImageLoader(
    maxCachedImages: Int = 48,
    private val maxRetries: Int = 3,
    private val backoffScheduleMs: LongArray = longArrayOf(0L, 2_000L, 6_000L),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val fetcher: (url: String, isOnline: Boolean) -> NetworkFetchResult<ImageBitmap> =
        { url, online -> SafeHttpBitmapFetcher.fetchImageBitmap(url, isOnline = online) }
) {
    private data class RetryRecord(val attempts: Int, val nextRetryAtMillis: Long)

    private val cache = object : LruCache<String, ImageBitmap>(maxCachedImages) {}
    private val inFlight = Collections.synchronizedSet(mutableSetOf<String>())
    private val retryRecords = ConcurrentHashMap<String, RetryRecord>()
    private val permanentFailures = Collections.synchronizedSet(mutableSetOf<String>())

    fun getCached(url: String): ImageBitmap? = cache.get(url)

    fun onConnectivityRestored() {
        retryRecords.clear()
    }

    suspend fun load(url: String, isOnline: Boolean): NetworkFetchResult<ImageBitmap> {
        cache.get(url)?.let { return NetworkFetchResult.Success(it) }
        if (!isOnline) {
            return NetworkFetchResult.Failure(NetworkErrorReason.OFFLINE, retryable = true)
        }
        if (permanentFailures.contains(url)) {
            return NetworkFetchResult.Failure(NetworkErrorReason.IO_ERROR, retryable = false)
        }
        val now = clock()
        val existing = retryRecords[url]
        if (existing != null) {
            if (existing.attempts >= maxRetries) {
                return NetworkFetchResult.Failure(
                    reason = NetworkErrorReason.IO_ERROR,
                    retryable = false,
                    message = "Max retries reached"
                )
            }
            if (now < existing.nextRetryAtMillis) {
                return NetworkFetchResult.Failure(
                    reason = NetworkErrorReason.IO_ERROR,
                    retryable = true,
                    message = "Retry backoff active"
                )
            }
        }
        if (!inFlight.add(url)) {
            return NetworkFetchResult.Failure(
                reason = NetworkErrorReason.IO_ERROR,
                retryable = true,
                message = "Request already in flight"
            )
        }
        return try {
            val result = withContext(Dispatchers.IO) { fetcher(url, isOnline) }
            when (result) {
                is NetworkFetchResult.Success -> {
                    cache.put(url, result.data)
                    retryRecords.remove(url)
                    result
                }
                is NetworkFetchResult.Failure -> {
                    if (!result.retryable) {
                        permanentFailures.add(url)
                    } else if (result.reason != NetworkErrorReason.OFFLINE) {
                        val nextAttempts = (existing?.attempts ?: 0) + 1
                        val delayMs = backoffScheduleMs.getOrElse(nextAttempts) {
                            backoffScheduleMs.lastOrNull() ?: 6_000L
                        }
                        retryRecords[url] = RetryRecord(nextAttempts, clock() + delayMs)
                    }
                    result
                }
            }
        } finally {
            inFlight.remove(url)
        }
    }
}
