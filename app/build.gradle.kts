/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

import com.android.build.api.variant.BuildConfigField

plugins {
	alias(libs.plugins.android.application)
	alias(libs.plugins.compose.compiler)
	alias(libs.plugins.kotlin.serialization)
	alias(libs.plugins.ksp)
	alias(libs.plugins.androidx.room3)
}

configurations.all {
	// remove material 2
	exclude(group = "org.jetbrains.compose.material", module = "material")
	exclude(group = "androidx.compose.material", module = "material")
	// cache SNAPSHOT dependencies for less time, default 24h
	resolutionStrategy.cacheChangingModulesFor(1, "hours")
}

kotlin {
	jvmToolchain(21)
}

val isTaskRelease =
	gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) || it.contains("preview", ignoreCase = true) }

android {
	namespace = "paige.navic"
	compileSdk = libs.versions.android.compileSdk.get().toInt()
	compileSdkMinor = libs.versions.android.compileSdkMinor.get().toInt()

	buildFeatures {
		resValues = true
		buildConfig = true
	}

	defaultConfig {
		applicationId = "paige.navic.wave"
		minSdk = libs.versions.android.minSdk.get().toInt()
		targetSdk = libs.versions.android.targetSdk.get().toInt()
		versionCode = providers.gradleProperty("waveVersionCode").map(String::toInt).orElse(63).get()
		versionName = providers.gradleProperty("waveVersionName").orElse("v1.0.0-beta03").get()
		multiDexEnabled = true

		ndk {
			abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a"))
			if (!isTaskRelease) {
				abiFilters.addAll(listOf("x86_64", "x86"))
			}
		}
	}

	signingConfigs {
		create("release") {
			keyAlias = System.getenv("SIGNING_KEY_ALIAS")
			keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
			storeFile = System.getenv("SIGNING_STORE_FILE")?.let(::File)
			storePassword = System.getenv("SIGNING_STORE_PASSWORD")
		}
	}

	buildTypes {
		release {
			isMinifyEnabled = true
			isProfileable = false
			isJniDebuggable = false
			isShrinkResources = true
			signingConfig = signingConfigs.findByName("release")?.takeIf { it.storeFile != null }
			proguardFiles(
				getDefaultProguardFile("proguard-android-optimize.txt"),
				"proguard-rules.pro"
			)
		}

		// The release build as a second app beside it, to test on a phone without a risk for the normal app.
		create("preview") {
			initWith(getByName("release"))
			matchingFallbacks += "release"
			applicationIdSuffix = ".test"
			resValue("string", "app_name", "Wave Test")
		}

		debug {
			applicationIdSuffix = ".debug"
			resValue("string", "app_name", "Wave (Dev)")
		}
	}

	defaultConfig {
		fun String?.wrapString(): String = this?.let {
			val escaped = it
				.removeSuffix("\n")
				.replace("\\", "\\\\")
				.replace("\n", "\\n")
				.replace("\"", "\\\"")
			"\"$escaped\""
		} ?: "null"

		// providers.exec, so that the configuration cache notices a new commit
		fun executeCommand(vararg args: String): String? = runCatching {
			providers.exec { commandLine(*args) }.standardOutput.asText.get()
		}.getOrNull()?.takeIf { it.isNotBlank() }

		val commitHash = executeCommand("git", "rev-parse", "HEAD")
		val commitMessage = executeCommand("git", "log", "-1", "--pretty=%B")
		val commitAuthor = executeCommand("git", "log", "-1", "--pretty=%an")
		val commitBranchName = executeCommand("git", "branch", "--show-current")

		// -PupdateUrl points a build at a local list of releases, to test the updater
		val updateUrl = providers.gradleProperty("updateUrl").orElse("https://api.github.com/repos/Shawn-0101/wave/releases").get()
		buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"")
		buildConfigField("String", "GIT_COMMIT_HASH", commitHash?.wrapString() ?: "\"unknown\"")
		buildConfigField("String", "GIT_COMMIT_MESSAGE", commitMessage?.wrapString() ?: "\"unknown\"")
		buildConfigField("String", "GIT_COMMIT_AUTHOR", commitAuthor?.wrapString() ?: "\"unknown\"")
		buildConfigField("String", "GIT_BRANCH_NAME", commitBranchName?.wrapString() ?: "\"unknown\"")
	}

	flavorDimensions += "version"
	productFlavors {
		create("default") {
			dimension = "version"
			isDefault = true
			buildConfigField("boolean", "FDROID", "false")
		}
		create("fdroid") {
			dimension = "version"
			description = "removes Discord RPC and update checker features"
			buildConfigField("boolean", "FDROID", "true")
		}
	}

	packaging {
		resources {
			excludes += "/okhttp3/**"
			excludes += "/*.properties"
			excludes += "/org/antlr/**"
			excludes += "/com/android/tools/smali/**"
			excludes += "/org/eclipse/jgit/**"
			excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
			excludes += "/org/bouncycastle/**"
			excludes += "/META-INF/{AL2.0,LGPL2.1}"
		}

		jniLibs {
			keepDebugSymbols.add("**/*.so")
		}
	}

	compileOptions {
		isCoreLibraryDesugaringEnabled = true

		sourceCompatibility = JavaVersion.VERSION_21
		targetCompatibility = JavaVersion.VERSION_21
	}

	dependenciesInfo {
		includeInApk = false
		includeInBundle = false
	}
}

/** The updater looks for this name in the GitHub releases. */
fun apkName(flavor: String?, buildType: String?) = when {
	buildType == "preview" -> "Wave.test.apk"
	flavor == "fdroid" -> "Wave.fdroid.apk"
	else -> "Wave.apk"
}

androidComponents {
	onVariants { variant ->
		variant.buildConfigFields?.put(
			"UPDATE_FILE", BuildConfigField("String", "\"${apkName(variant.flavorName, variant.buildType)}\"", null)
		)
		variant.outputs.forEach { output ->
			output.outputFileName = apkName(variant.flavorName, variant.buildType)
		}
	}
	onVariants(selector().withBuildType("release")) {
		it.packaging.resources.excludes.apply {
			add("/**/*.version")
			add("/kotlin-tooling-metadata.json")
			add("/DebugProbesKt.bin")
			add("/**/*.kotlin_builtins")
		}
	}
}

room3 {
	schemaDirectory("$projectDir/schemas")
}

dependencies {
	testImplementation(kotlin("test-junit"))
	// Compose
	implementation(libs.compose.runtime)
	implementation(libs.compose.foundation)
	implementation(libs.compose.ui)
	implementation(libs.compose.material3)
	implementation(libs.compose.material3.adaptive.nav)
	implementation(libs.compose.material3.windowSize)

	// Androidx
	implementation(libs.androidx.activity.compose)
	implementation(libs.androidx.lifecycle.viewmodel)
	implementation(libs.androidx.lifecycle.runtime)
	implementation(libs.androidx.lifecycle.process)
	implementation(libs.androidx.datastore.preferences)
	implementation(libs.androidx.animation.graphics)
	implementation(libs.androidx.sqlite.bundled)
	implementation(libs.androidx.room3.runtime)
	implementation(libs.androidx.navigation3.ui)
	implementation(libs.androidx.media3.exoplayer)
	implementation(libs.androidx.media3.session)
	implementation(libs.androidx.media3.datasource.okhttp)
	implementation(libs.androidx.media3.decoder.ffmpeg)
	implementation(libs.androidx.annotation)
	implementation(libs.androidx.recyclerview)
	implementation(libs.androidx.glance.appwidget)
	implementation(libs.androidx.glance.material3)
	implementation(libs.androidx.browser)
	implementation(libs.androidx.work.runtime.ktx)

	// Kotlinx
	implementation(libs.kotlinx.datetime)
	implementation(libs.kotlinx.serialization.json)
	implementation(libs.kotlinx.collections.immutable)

	// Networking
	implementation(libs.ktor.client.core)
	implementation(libs.ktor.client.okhttp)
	implementation(libs.ktor.client.contentNegotiation)
	implementation(libs.ktor.serialization.json)
	implementation(libs.coil.compose)
	implementation(libs.coil.network.ktor3)
	implementation(libs.coil.gif)

	// Compose 3rd party
	implementation(libs.kmpalette.core)
	implementation(libs.kmpalette.network)
	implementation(libs.materialKolor)
	implementation(libs.composePipette)
	implementation(libs.multiplatformSettings)

	// Paging
	implementation(libs.androidx.paging.common)
	implementation(libs.androidx.paging.compose)
	implementation(libs.androidx.room3.paging)

	// Misc
	implementation(libs.koin.core)
	implementation(libs.koin.android)
	implementation(libs.koin.compose)
	implementation(libs.koin.compose.viewmodel)
	implementation(libs.koin.androidx.workmanager)
	implementation(libs.subsonicKotlin)
	"defaultImplementation"(libs.antisocialcord)
	ksp(libs.androidx.room3.compiler)
	implementation(libs.cryptohash)
	implementation(libs.mimetypes)
	coreLibraryDesugaring(libs.desugar.jdk.libs)
}
