plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.spotless)
    signing
}

android {
    namespace = "com.novaboard.ime"
    compileSdk = 37

    val releaseRepository =
        providers.gradleProperty("release.repository").orElse("skynight137/nova-board").get().trim()
    require(releaseRepository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) {
        "release.repository must use the OWNER/REPOSITORY format"
    }
    val releaseChannel =
        if (version.toString().substringBefore('+').contains('-')) "development" else "stable"
    val releaseRepositoryUrl = "https://github.com/$releaseRepository"
    val releasePageUrl = "$releaseRepositoryUrl/releases"

    defaultConfig {
        applicationId = "com.novaboard.ime"
        minSdk = 26
        targetSdk = 37
        versionName = version.toString()
        versionCode =
            version.toString().substringBefore('+').let { releaseVersion ->
                val parts = releaseVersion.split('-', limit = 2)
                val stable = parts[0].split('.').map(String::toInt)
                val prereleaseNumber =
                    parts.getOrNull(1)?.split('.')?.lastOrNull()?.toIntOrNull()?.coerceIn(1, 98)
                        ?: 99
                stable[0] * 10_000_000 + stable[1] * 10_000 + stable[2] * 100 + prereleaseNumber
            }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "RELEASE_PAGE_URL", "\"$releasePageUrl\"")
        buildConfigField("String", "RELEASE_CHANNEL", "\"$releaseChannel\"")
        val klipyApiKey =
            System.getenv("KLIPY_API_KEY")
                ?: providers.gradleProperty("KLIPY_API_KEY").orElse("").get()
        buildConfigField(
            "String",
            "KLIPY_API_KEY",
            "\"${klipyApiKey.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
        val releaseSigningPublicKey =
            providers.gradleProperty("releaseSigningPublicKeyB64").orElse("").get().trim()
        val releaseSigningKeyFingerprint =
            providers.gradleProperty("releaseSigningKeyFingerprint").orElse("").get().trim()
        buildConfigField("String", "RELEASE_SIGNING_PUBLIC_KEY_B64", "\"$releaseSigningPublicKey\"")
        buildConfigField(
            "String",
            "RELEASE_SIGNING_KEY_FINGERPRINT",
            "\"$releaseSigningKeyFingerprint\"",
        )
    }

    signingConfigs {
        // Private release keystore (android/keystore.jks) — gitignored, never committed.
        // In CI it's written from the base64-encoded KEYSTORE secret (see
        // .github/workflows/release.yml); locally it's generated via keytool.
        create("release") {
            val keystoreFile = file("keystore.jks")
            val keyStorePassword = System.getenv("KEYSTORE_PASSWORD")
            val keyStoreEntryPassword = System.getenv("KEYSTORE_ENTRY_PASSWORD")
            val keyStoreEntryAlias = System.getenv("KEYSTORE_ENTRY_ALIAS")
            if (
                keystoreFile.exists() &&
                    keyStorePassword != null &&
                    keyStoreEntryPassword != null &&
                    keyStoreEntryAlias != null
            ) {
                storeFile = keystoreFile
                storePassword = keyStorePassword
                keyAlias = keyStoreEntryAlias
                keyPassword = keyStoreEntryPassword
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = true
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "RELEASE_CHANNEL", "\"development\"")
        }
        release {
            if (signingConfigs.getByName("release").storeFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            isShrinkResources = true
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_24
        targetCompatibility = JavaVersion.VERSION_24
    }

    testOptions {
        unitTests {
            // compileSdk's android.jar only carries method *signatures* for
            // framework classes (org.json included) — every body throws at
            // runtime unless the real implementation is on the test
            // classpath (see the `org.json:json` test dependency below) or
            // this flag lets untested calls return a default value instead
            // of throwing, e.g. android.util.Log.d() from code paths a pure
            // logic test doesn't exercise directly.
            isReturnDefaultValues = true
            // Robolectric needs real Android resources/manifest on the test
            // classpath to build its simulated Context — without this the
            // Robolectric-based tests below fail to resolve the app's
            // manifest/resources.
            isIncludeAndroidResources = true
        }
    }

    lint {
        abortOnError = true
        // Existing warnings are frozen in the baseline; any new issue fails CI.
        // Regenerate deliberately with :android:updateLintBaseline after triage.
        warningsAsErrors = true
        baseline = file("lint-baseline.xml")
        disable += "HardwareIds"
        disable += "HardcodedText"
        disable += "LongLogTag"
        disable += "SuspiciousIndentation"
        disable += "NotifyDataSetChanged"
        disable += "TooManyViews"
        disable += "SetTextI18n"
        disable += "ConstantLocale"
        disable += "IconLocation"
        disable += "DefaultLocale"
        // Version-freshness checks embed the latest available version in their
        // message, so they can never match a frozen baseline; Dependabot owns
        // update notifications instead.
        disable += "AndroidGradlePluginVersion"
        disable += "GradleDependency"
        disable += "NewerVersionAvailable"
    }
}

base.archivesName.set(rootProject.name)

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_24
    }
}

spotless {
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**/*.kt")
        ktfmt().kotlinlangStyle()
    }
    kotlinGradle {
        target("**/*.kts")
        targetExclude("**/build/**/*.kts")
        ktfmt().kotlinlangStyle()
    }
    format("misc") {
        target(
            "*.json",
            ".github/**/*.yml",
            "android/src/**/*.xml",
            "*.md",
            "*.gitignore",
            "*.properties",
            "*.sh",
        )
        targetExclude("package-lock.json", "CHANGELOG.md")
        trimTrailingWhitespace()
        endWithNewline()
    }
}

// Fail loudly instead of silently signing with the debug keystore (or
// producing an unsigned/unreleasable build) when the release keystore or
// secrets are missing — but only when a release variant is actually being
// assembled/bundled. Checking eagerly inside the `release {}` signing config
// above would break every task (including `tasks`, `assembleDebug`, `test`)
// on a fresh checkout that hasn't generated android/keystore.jks yet.
gradle.taskGraph.whenReady {
    val buildingRelease = allTasks.any { it.name.matches(Regex("(?i).*release.*")) }
    if (buildingRelease && android.signingConfigs.getByName("release").storeFile == null) {
        throw GradleException(
            "Release signing is not configured: android/keystore.jks is missing, or " +
                "KEYSTORE_PASSWORD / KEYSTORE_ENTRY_ALIAS / KEYSTORE_ENTRY_PASSWORD are not " +
                "set. Generate a private release keystore (keytool -genkeypair ... -keystore " +
                "android/keystore.jks) and set all three env vars/secrets before building a " +
                "release APK. The release build type must never fall back to signingConfigs.debug."
        )
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.preference:preference-ktx:1.2.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.json)
}
