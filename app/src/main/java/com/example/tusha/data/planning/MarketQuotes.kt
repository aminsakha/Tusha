package com.example.tusha.data.planning

import com.example.tusha.data.finance.Tehran
import com.example.tusha.data.finance.latinDigits
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

enum class MarketProvider(val label: String) {
    WALLEX("والکس"), TGJU("شبکهٔ اطلاع‌رسانی طلا و ارز"), NAVASAN("نوسان"),
}

internal val publicMarketProviders = listOf(MarketProvider.WALLEX, MarketProvider.TGJU)

data class MarketQuote(
    val price: BigDecimal,
    val source: String,
    val publishedAt: Instant?,
    val retrievedAt: Instant,
) {
    fun equivalent(toman: Long, decimals: Int): BigDecimal =
        toman.toBigDecimal().divide(price, decimals, RoundingMode.DOWN)
}

fun resolveUsd(tgju: MarketQuote?, navasan: MarketQuote?): MarketQuote? {
    if (tgju == null || navasan == null) return tgju ?: navasan
    val tgjuTime = requireNotNull(tgju.publishedAt)
    val navasanTime = requireNotNull(navasan.publishedAt)
    val latest = if (tgjuTime >= navasanTime) tgju else navasan
    val difference = (tgju.price - navasan.price).abs()
    if (Duration.between(tgjuTime, navasanTime).abs() <= Duration.ofMinutes(30) &&
        difference <= tgju.price.min(navasan.price).movePointLeft(2)
    ) {
        return latest.copy(
            price = (tgju.price + navasan.price).divide(BigDecimal.valueOf(2)),
            source = "${tgju.source} و ${navasan.source}",
            retrievedAt = maxOf(tgju.retrievedAt, navasan.retrievedAt),
        )
    }
    return latest
}

private val tgjuFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT)
private val oldestQuote = Instant.parse("2000-01-01T00:00:00Z")
private val quoteNumber = Regex("""(?:[0-9]{1,16}|[0-9]{1,3}(?:,[0-9]{3}){1,5})(?:\.[0-9]{1,32})?""")

internal fun parseQuote(provider: MarketProvider, body: String, retrievedAt: Instant): MarketQuote {
    val root = Json.parseToJsonElement(body).jsonObject
    val (number, publishedAt) = when (provider) {
        MarketProvider.WALLEX -> root.getValue("result").jsonObject.getValue("carats_18").jsonPrimitive.content to null
        MarketProvider.TGJU -> {
            val value = root.getValue("current").jsonObject.getValue("price_dollar_rl").jsonObject
            val at = LocalDateTime.parse(value.getValue("ts").jsonPrimitive.content, tgjuFormat).atZone(Tehran)
            value.getValue("p").jsonPrimitive.content to at.toInstant()
        }
        MarketProvider.NAVASAN -> {
            val value = root.getValue("usd_sell").jsonObject
            val at = Instant.ofEpochSecond(value.getValue("timestamp").jsonPrimitive.content.toLong())
            value.getValue("value").jsonPrimitive.content to at
        }
    }
    val normalized = latinDigits(number.trim()).replace('٬', ',').replace('٫', '.')
    require(normalized.matches(quoteNumber))
    val price = normalized.replace(",", "").toBigDecimal()
        .let { if (provider == MarketProvider.TGJU) it.movePointLeft(1) else it }
    require(price.signum() > 0)
    require(publishedAt == null || publishedAt in oldestQuote..retrievedAt.plusSeconds(300))
    return MarketQuote(price, provider.label, publishedAt, retrievedAt)
}

sealed interface QuoteState {
    data object Loading : QuoteState
    data object Failed : QuoteState
    data class Ready(val quote: MarketQuote) : QuoteState
}

internal class MarketSession(
    parent: CoroutineScope,
    private val fetch: suspend (MarketProvider) -> MarketQuote = ::fetchQuote,
    private val timeoutMillis: Long = 5_000,
    providers: List<MarketProvider> = publicMarketProviders,
) {
    private val scope = CoroutineScope(parent.coroutineContext + Job(parent.coroutineContext[Job]))
    private val mutable = MutableStateFlow(providers.associateWith<MarketProvider, QuoteState> { QuoteState.Loading })
    val quotes = mutable.asStateFlow()

    init { providers.forEach(::request) }

    fun retry(providers: List<MarketProvider>) {
        providers.distinct().filter { mutable.value[it] == QuoteState.Failed }.forEach(::request)
    }

    private fun request(provider: MarketProvider) {
        mutable.update { it + (provider to QuoteState.Loading) }
        scope.launch {
            val result = try {
                withTimeoutOrNull(timeoutMillis) { QuoteState.Ready(fetch(provider)) } ?: QuoteState.Failed
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                QuoteState.Failed
            }
            coroutineContext.ensureActive()
            mutable.update { it + (provider to result) }
        }
    }

    fun close() = scope.cancel()

    fun pause() {
        scope.coroutineContext[Job]?.cancelChildren()
        mutable.update { quotes -> quotes.mapValues { (_, state) ->
            if (state == QuoteState.Loading) QuoteState.Failed else state
        } }
    }
}

private suspend fun fetchQuote(provider: MarketProvider): MarketQuote {
    val url = when (provider) {
        MarketProvider.WALLEX -> "https://api.wallex.ir/v1/gold-price"
        MarketProvider.TGJU -> "https://call1.tgju.org/ajax.json"
        MarketProvider.NAVASAN -> error("Navasan requires a server-side integration.")
    }
    return parseQuote(provider, download(url), Instant.now())
}

private suspend fun download(url: String): String = suspendCancellableCoroutine { continuation ->
    val connection = AtomicReference<HttpsURLConnection?>()
    continuation.invokeOnCancellation {
        Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { connection.getAndSet(null)?.disconnect() })
    }
    Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable {
        val body = try {
            if (!continuation.isActive) return@Runnable
            val request = URI(url).toURL().openConnection() as HttpsURLConnection
            connection.set(request)
            try {
                if (!continuation.isActive) return@Runnable
                request.connectTimeout = 5_000
                request.readTimeout = 5_000
                request.useCaches = false
                request.instanceFollowRedirects = false
                request.setRequestProperty("Accept", "application/json")
                request.setRequestProperty("Cache-Control", "no-store, no-cache")
                check(request.responseCode == 200)
                request.inputStream.bufferedReader(Charsets.UTF_8).use { input ->
                    val result = StringBuilder()
                    val buffer = CharArray(8_192)
                    while (continuation.isActive) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        result.append(buffer, 0, count)
                        check(result.length <= 1_000_000)
                    }
                    result.toString()
                }
            } finally {
                connection.getAndSet(null)?.disconnect()
            }
        } catch (_: Exception) {
            null
        }
        if (continuation.isActive) {
            continuation.resume(body ?: "")
        }
    })
}
