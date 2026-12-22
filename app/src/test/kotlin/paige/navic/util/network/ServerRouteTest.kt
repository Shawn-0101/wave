package paige.navic.util.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerRouteTest {
	private val lan = "http://192.168.1.10:4533".toHttpUrl()
	private val account = ServerAccount("https://music.example.com".toHttpUrl(), "user", "s3cret", listOf(lan))

	private class Harness(probe: suspend (String, ServerAccount) -> HttpUrl?, budget: Long = 5_000) {
		var network: String? = "wifi"
		var now = 0L
		var failAlternate = false
		var onSend: (Call) -> Unit = {}
		val route = ServerRoute({ network }, CoroutineScope(SupervisorJob() + Dispatchers.Default), probe, { now }, budget)
		val sent = mutableListOf<HttpUrl>()
		lateinit var acc: ServerAccount
		val client = OkHttpClient.Builder()
			.addInterceptor(route.interceptor { acc })
			.addInterceptor(Interceptor { chain ->
				val url = chain.request().url
				synchronized(sent) { sent += url }
				onSend(chain.call())
				if (failAlternate && url.host == "192.168.1.10") throw IOException("gone")
				Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
					.body("".toResponseBody()).build()
			})
			.build()

		fun get(path: String = "/rest/ping.view") =
			client.newCall(Request.Builder().url("https://music.example.com$path").build()).execute().close()
	}

	@Test
	fun manyConcurrentRequestsShareOneProbe() {
		val probes = AtomicInteger()
		val h = Harness({ _, _ -> probes.incrementAndGet(); delay(100); lan }).apply { acc = account }
		val pool = Executors.newFixedThreadPool(50)
		val done = CountDownLatch(50)
		repeat(50) { pool.execute { h.get(); done.countDown() } }
		done.await()
		pool.shutdown()
		assertEquals(1, probes.get())
		assertTrue(h.sent.all { it.host == "192.168.1.10" && it.port == 4533 })
	}

	@Test
	fun aNewNetworkProbesAgainAndNoNetworkUsesTheMainAddress() {
		val probes = AtomicInteger()
		val h = Harness({ net, _ -> probes.incrementAndGet(); if (net == "wifi") lan else null }).apply { acc = account }
		h.get()
		h.network = "mobile"
		h.get()
		assertEquals(2, probes.get())
		assertEquals("music.example.com", h.sent.last().host)
		h.network = null
		h.get()
		assertEquals(2, probes.get())
		assertEquals("music.example.com", h.sent.last().host)
	}

	@Test
	fun aSlowProbeIsCutAtTheBudget() {
		val h = Harness({ _, _ -> delay(10_000); lan }, budget = 200).apply { acc = account }
		val start = System.nanoTime()
		h.get()
		assertTrue((System.nanoTime() - start) / 1_000_000 < 2_000)
		assertEquals("music.example.com", h.sent.single().host)
	}

	@Test
	fun aThrowingProbeFallsBackToTheMainAddress() {
		val h = Harness({ _, _ -> throw IOException("no route") }).apply { acc = account }
		h.get()
		assertEquals("music.example.com", h.sent.single().host)
	}

	@Test
	fun aFailingAlternateIsProbedAgainOnTheNextRequest() {
		val probes = AtomicInteger()
		val h = Harness({ _, _ -> probes.incrementAndGet(); lan }).apply { acc = account; failAlternate = true }
		runCatching { h.get() }
		h.failAlternate = false
		h.get()
		assertEquals(2, probes.get())
	}

	@Test
	fun aCancelledRequestKeepsTheAlternate() {
		val probes = AtomicInteger()
		val h = Harness({ _, _ -> probes.incrementAndGet(); lan }).apply { acc = account; onSend = { it.cancel() }; failAlternate = true }
		runCatching { h.get() }
		h.onSend = {}
		h.failAlternate = false
		h.get()
		assertEquals(1, probes.get())
	}

	@Test
	fun answersExpireFoundAfterMinutesNotFoundAfterSeconds() {
		val probes = AtomicInteger()
		var answer: HttpUrl? = null
		val h = Harness({ _, _ -> probes.incrementAndGet(); answer }).apply { acc = account }
		h.get()
		h.now += 29_000; h.get()
		assertEquals(1, probes.get())
		h.now += 2_000; answer = lan; h.get()
		assertEquals(2, probes.get())
		h.now += 4 * 60_000; h.get()
		assertEquals(2, probes.get())
		h.now += 2 * 60_000; h.get()
		assertEquals(3, probes.get())
	}

	@Test
	fun otherHostsAndAccountsWithoutAlternatesAreLeftAlone() {
		val probes = AtomicInteger()
		val h = Harness({ _, _ -> probes.incrementAndGet(); lan }).apply { acc = account.copy(alternates = emptyList()) }
		h.get()
		h.acc = account
		h.client.newCall(Request.Builder().url("https://api.listenbrainz.org/1/x").build()).execute().close()
		assertEquals(0, probes.get())
	}

	@Test
	fun accountOwnsOnlyItsOwnHosts() {
		assertTrue(account.owns("MUSIC.example.com"))
		assertTrue(account.owns("192.168.1.10"))
		assertTrue(!account.owns("api.listenbrainz.org"))
		assertTrue("s3cret" !in account.toString())
	}

	@Test
	fun proxyAcceptsOnlyPlainHostAndPort() {
		assertEquals(Proxy.Type.HTTP, proxyOf("http://10.0.0.1:8080")?.type())
		assertEquals(Proxy.Type.SOCKS, proxyOf("socks5://10.0.0.1:1080")?.type())
		assertNull(proxyOf("http://10.0.0.1:8080/path"))
		assertNull(proxyOf("http://user:pw@10.0.0.1:8080"))
		assertNull(proxyOf("not a url"))
	}
}
