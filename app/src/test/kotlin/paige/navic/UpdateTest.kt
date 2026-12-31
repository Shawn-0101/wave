/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import paige.navic.domain.manager.update.GitHubRelease
import paige.navic.domain.manager.update.findUpdate
import paige.navic.domain.manager.update.isNewer

class UpdateTest {
	private fun release(tag: String, file: String, draft: Boolean = false) =
		GitHubRelease(tag, assets = listOf(GitHubRelease.Asset(file, 1, null, "https://example.org/$tag")), draft = draft)

	@Test
	fun versionsAreInTheRightOrder() {
		val order = listOf("v1.0.0-beta03", "v1.0.0-beta04-test1", "v1.0.0-beta04-test2", "v1.0.0-beta04", "v1.0.0-beta10", "v1.0.0", "v1.0.1", "v1.10.0")
		for ((old, new) in order.zipWithNext()) {
			assertTrue("$new after $old", isNewer(new, old))
			assertFalse(isNewer(old, new))
		}
		assertFalse(isNewer("v1.0.0", "v1.0.0"))
		assertFalse(isNewer("nightly", "v1.0.0"))
	}

	@Test
	fun eachAppGetsOnlyItsOwnFiles() {
		val releases = listOf(
			release("v1.0.0-beta05", "Wave.fdroid.apk", draft = true),
			release("v1.0.0-beta04-test1", "Wave.test.apk"),
			release("v1.0.0-beta04-test2", "Wave.test.apk"),
			release("v1.0.0-beta03", "Wave.fdroid.apk")
		)
		assertEquals("v1.0.0-beta04-test2", findUpdate(releases, "v1.0.0-beta03", "Wave.test.apk")?.version)
		assertNull(findUpdate(releases, "v1.0.0-beta03", "Wave.fdroid.apk"))
		assertNull(findUpdate(releases, "v1.0.0-beta04-test2", "Wave.test.apk"))
	}
}
