/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util.network

import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager

/**
 * Trusts any certificate from the user's own server hosts (the "Ignore SSL certificates" option)
 * and validates every other host normally, so third-party hosts are never exposed.
 */
internal class NoopTrustManager(
	private val isServerHost: (String?) -> Boolean
) : X509ExtendedTrustManager() {
	private val default = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
		.apply { init(null as KeyStore?) }
		.trustManagers.filterIsInstance<X509ExtendedTrustManager>().first()

	override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) {
		val host = (socket as? SSLSocket)?.handshakeSession?.peerHost
		if (!isServerHost(host)) default.checkServerTrusted(chain, authType, socket)
	}

	override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) {
		if (!isServerHost(engine.peerHost)) default.checkServerTrusted(chain, authType, engine)
	}

	// no host available here, so validate normally
	override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
		default.checkServerTrusted(chain, authType)

	override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
		default.checkClientTrusted(chain, authType)

	override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) =
		default.checkClientTrusted(chain, authType, socket)

	override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) =
		default.checkClientTrusted(chain, authType, engine)

	override fun getAcceptedIssuers(): Array<X509Certificate> = default.acceptedIssuers
}
