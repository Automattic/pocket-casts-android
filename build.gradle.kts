import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.dsl.Lint
import com.android.build.gradle.AppPlugin
import com.android.build.gradle.BasePlugin
import com.android.build.gradle.LibraryPlugin
import com.automattic.android.measure.reporters.InternalA8cCiReporter
import com.automattic.android.measure.reporters.RemoteBuildCacheMetricsReporter
import com.automattic.android.measure.reporters.SlowSlowTasksMetricsReporter
import com.diffplug.gradle.spotless.SpotlessTask
import com.google.devtools.ksp.gradle.KspExtension
import com.google.devtools.ksp.gradle.KspGradleSubplugin
import com.google.gms.googleservices.GoogleServicesTask
import io.sentry.android.gradle.extensions.SentryPluginExtension
import io.sentry.android.gradle.tasks.SentryCliExecTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmCompilerOptions
import org.jetbrains.kotlin.gradle.plugin.KotlinBasePlugin
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.aboutlibraries) apply false
    alias(libs.plugins.spotless)
    alias(libs.plugins.sentry) apply false
    alias(libs.plugins.kotlin.parcelize) apply false
    alias(libs.plugins.measure.builds)
    alias(libs.plugins.protobuf) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.dependency.analysis)
    alias(libs.plugins.room) apply false
}

apply(from = rootProject.file("dependencies.gradle.kts"))
apply(from = "scripts/git-hooks/install.gradle")

measureBuilds {
    enable = project.extra.properties["measureBuildsEnabled"]?.toString().toBoolean()
    onBuildMetricsReadyListener {
        val report = this@onBuildMetricsReadyListener
        SlowSlowTasksMetricsReporter.report(report)
        RemoteBuildCacheMetricsReporter.report(report)
        InternalA8cCiReporter.reportBlocking(
            metricsReport = report,
            projectName = "pocketcasts",
            authToken = project.extra.get("appsMetricsToken").toString(),
        )
    }
    attachGradleScanId = false
}

dependencyAnalysis {
    structure {
        ignoreKtx(true)
    }

    issues {
        all {
            onUsedTransitiveDependencies {
                severity("warn")
            }

            onRuntimeOnly {
                severity("warn")
                exclude("org.jetbrains.kotlinx:kotlinx-coroutines-android")
            }

            onUnusedDependencies {
                // Mockito Android is incorrectly reported
                // We need it to run instrumentation tests that mock Android classes
                exclude("org.mockito:mockito-android")
                // Multiplatform artifact that the plugin only sees as its Android variant
                exclude("sh.calvin.reorderable:reorderable")
            }
        }

        // The Hilt Gradle plugin fails the build without hilt-android, even when no code uses it directly
        listOf(
            ":modules:services:coroutines",
            ":modules:services:media-noop",
            ":modules:services:payment",
        ).forEach { path ->
            project(path) {
                onUnusedDependencies {
                    exclude("com.google.dagger:hilt-android")
                }
            }
        }

        project(":app") {
            onIncorrectConfiguration {
                severity("warn")
                exclude("org.jetbrains.kotlin:kotlin-stdlib")
            }
        }

        project(":wear") {
            onIncorrectConfiguration {
                severity("warn")
                exclude("org.jetbrains.kotlin:kotlin-stdlib")
            }
        }

        project(":automotive") {
            onIncorrectConfiguration {
                severity("warn")
                exclude("org.jetbrains.kotlin:kotlin-stdlib")
            }
        }

        project(":tv") {
            onIncorrectConfiguration {
                severity("warn")
                exclude("org.jetbrains.kotlin:kotlin-stdlib")
            }
        }
    }
}

val ktlintVersion = libs.versions.ktlint.asProvider().get()
val ktlintComposeRules = libs.ktlint.compose.rules.get().toString()
val spotlessPreCommitFiles = providers.gradleProperty("spotlessPreCommitFiles").orNull
    ?.let { fileList ->
        file(fileList)
            .readLines()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map { rootProject.file(it) }
            .filter { it.isFile }
    }
val spotlessPreCommitKotlinFiles = spotlessPreCommitFiles?.filter { file ->
    val path = file.relativeTo(rootDir).invariantSeparatorsPath
    path.endsWith(".kt") &&
        "/uniffi/" !in path &&
        (
            path.startsWith("app/src/") ||
                path.startsWith("automotive/src/") ||
                path.startsWith("tv/src/") ||
                path.startsWith("wear/src/") ||
                (path.startsWith("modules/") && "/src/" in path)
            )
}
val spotlessPreCommitKotlinGradleFiles = spotlessPreCommitFiles?.filter { file ->
    val path = file.relativeTo(rootDir).invariantSeparatorsPath
    path.endsWith(".kts") && "/" !in path
}

spotless {
    val ktLintConfigOverride = mapOf(
        "ktlint_standard_function-expression-body" to "disabled",
        "ktlint_standard_multiline-expression-wrapping" to "disabled",
        "ktlint_standard_backing-property-naming" to "disabled",
        "ktlint_function_naming_ignore_when_annotated_with" to "Composable",
    )
    val ktLintConfigComposeOverride = mapOf(
        "ktlint_compose_compositionlocal-allowlist" to "disabled",
    )

    kotlin {
        if (spotlessPreCommitKotlinFiles != null) {
            target(spotlessPreCommitKotlinFiles)
        } else {
            target(
                fileTree(rootDir) {
                    include(
                        "app/src/**/*.kt",
                        "automotive/src/**/*.kt",
                        "modules/**/src/**/*.kt",
                        "tv/src/**/*.kt",
                        "wear/src/**/*.kt",
                    )
                    exclude(
                        "**/build/**",
                        "**/uniffi/**",
                        "vendor/**",
                        ".git/**",
                        ".gradle/**",
                        ".idea/**",
                    )
                },
            )
        }
        ktlint(ktlintVersion)
            .editorConfigOverride(ktLintConfigOverride + ktLintConfigComposeOverride)
            .customRuleSets(listOf(ktlintComposeRules))
    }

    kotlinGradle {
        if (spotlessPreCommitKotlinGradleFiles != null) {
            target(spotlessPreCommitKotlinGradleFiles)
        } else {
            target("*.kts")
        }
        ktlint(ktlintVersion).editorConfigOverride(ktLintConfigOverride)
    }
}

tasks.withType(SpotlessTask::class.java).configureEach {
    notCompatibleWithConfigurationCache("https://github.com/diffplug/spotless/issues/987")
}

val javaTarget = JvmTarget.fromTarget(libs.versions.java.get())

// Parses the numeric part of a Kotlin version such as "2.5.0" or "2.6.0-Beta1".
fun String.toKotlinVersion(): KotlinVersion {
    val parts = substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
    return KotlinVersion(parts[0], parts[1], parts[2])
}

subprojects {
    apply(plugin = rootProject.libs.plugins.dependency.analysis.get().pluginId)

    // Dagger bundles a kotlin-metadata-jvm that can't read metadata newer than its own Kotlin version, which fails
    // Hilt's annotation processing: https://github.com/google/dagger/issues/5415. Raise any older request to the
    // project's Kotlin version, and leave newer ones alone so a future Dagger release is never downgraded.
    val kotlinVersion = rootProject.libs.versions.kotlin.asProvider().get()
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin" && requested.name == "kotlin-metadata-jvm") {
                val requestedVersion = requested.version
                if (requestedVersion == null || requestedVersion.toKotlinVersion() < kotlinVersion.toKotlinVersion()) {
                    useVersion(kotlinVersion)
                    because("Older kotlin-metadata-jvm versions can't read the project's Kotlin metadata")
                }
            }
        }
    }

    plugins.withType<KotlinBasePlugin>().configureEach {
        tasks.withType<KotlinCompilationTask<KotlinJvmCompilerOptions>>().configureEach {
            compilerOptions {
                jvmTarget.set(javaTarget)
                allWarningsAsErrors.set(true)
                optIn.addAll("kotlin.RequiresOptIn")
            }
        }
    }

    plugins.withType<KspGradleSubplugin>().configureEach {
        configure<KspExtension> {
            arg("skipPrivatePreviews", "true")
        }
    }

    plugins.withId(rootProject.libs.plugins.sentry.get().pluginId) {
        applyCommonSentryConfiguration()
    }

    configurations.configureEach {
        // Exclude the NDK from the Sentry Android SDK as we don't use it.
        exclude("io.sentry", "sentry-android-ndk")

        // https://github.com/android/android-test/issues/999
        if (name == "androidTestImplementation") {
            exclude("com.google.protobuf", "protobuf-lite")
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        sourceCompatibility = javaTarget.target
        targetCompatibility = javaTarget.target
    }

    val configureLint: Lint.() -> Unit = {
        baseline = project.file("lint-baseline.xml")
        lintConfig = rootProject.file("lint.xml")
        xmlReport = true
        sarifReport = System.getenv()["CI"].toBoolean()
        abortOnError = true

        checkAllWarnings = false
        warningsAsErrors = false

        checkTestSources = false
        checkGeneratedSources = false

        // Uncomment this when regenerating baseline files
        // ignoreWarnings = true

        // There's no point in slowing down assembling of release builds
        // since we execute lint explicitly on CI in a separate action
        checkReleaseBuilds = false
    }

    val canSignRelease = project.property("canSignRelease") == true

    plugins.withType<BasePlugin>().configureEach {
        configure<CommonExtension> {
            compileSdk = project.property("compileSdkVersion") as Int

            with(compileOptions) {
                isCoreLibraryDesugaringEnabled = true
                sourceCompatibility = JavaVersion.toVersion(javaTarget.target)
                targetCompatibility = JavaVersion.toVersion(javaTarget.target)
            }

            with(defaultConfig) {
                minSdk = project.property("minSdkVersion") as Int

                buildConfigField("boolean", "IS_PROTOTYPE", "false")

                buildConfigField("int", "VERSION_CODE", "${project.property("versionCode")}")
                buildConfigField("String", "VERSION_NAME", "\"${project.property("versionName")}\"")
                buildConfigField("String", "SETTINGS_ENCRYPT_SECRET", "\"${project.property("settingsEncryptSecret")}\"")
                buildConfigField("String", "SHARING_SERVER_SECRET", "\"${project.property("sharingServerSecret")}\"")
                buildConfigField("String", "GOOGLE_SIGN_IN_SERVER_CLIENT_ID", "\"${project.property("googleSignInServerClientId")}\"")
                buildConfigField("String", "SENTRY_DSN", "\"${project.property("pocketcastsSentryDsn")}\"")
                buildConfigField("String", "BUILD_PLATFORM", "\"${project.property("buildPlatform")}\"")
                buildConfigField("String", "ENCRYPTION_KEY", "\"${project.property("encryptionKey")}\"")
                buildConfigField("String", "APP_SECRET", "\"${project.property("appSecret")}\"")
                buildConfigField("String", "META_APP_ID", "\"${project.property("metaAppId")}\"")

                buildConfigField("String", "SERVER_MAIN_URL", "\"https://refresh.pocketcasts.com\"")
                buildConfigField("String", "SERVER_API_URL", "\"https://api.pocketcasts.com\"")
                buildConfigField("String", "SERVER_CACHE_URL", "\"https://cache.pocketcasts.com\"")
                buildConfigField("String", "SEARCH_API_URL", "\"https://search.pocketcasts.com\"")
                buildConfigField("String", "SERVER_CACHE_HOST", "\"cache.pocketcasts.com\"")
                buildConfigField("String", "SERVER_STATIC_URL", "\"https://static.pocketcasts.com\"")
                buildConfigField("String", "SERVER_SHARING_URL", "\"https://sharing.pocketcasts.com\"")
                buildConfigField("String", "SERVER_SHORT_URL", "\"https://pca.st\"")
                buildConfigField("String", "SERVER_SHORT_HOST", "\"pca.st\"")
                buildConfigField("String", "SERVER_WEB_PLAYER_HOST", "\"play.pocketcasts.com\"")
                buildConfigField("String", "WEB_BASE_HOST", "\"pocketcasts.com\"")
                buildConfigField("String", "SERVER_LIST_URL", "\"https://lists.pocketcasts.com\"")
                buildConfigField("String", "SERVER_LIST_HOST", "\"lists.pocketcasts.com\"")
                buildConfigField("String", "SERVER_SHOW_NOTES_URLS", "\"https://shownotes.pocketcasts.com\"")
                buildConfigField("String", "WEB_FEEDS_API_URL", "\"https://web-feeds-api.pocketcasts.com\"")

                testInstrumentationRunner = project.property("testInstrumentationRunner") as String
                testApplicationId = "au.com.shiftyjelly.pocketcasts.test${project.name.replace("-", "_")}"
                vectorDrawables.useSupportLibrary = true
            }

            testOptions.animationsDisabled = true

            packaging.resources.excludes += listOf(
                "META-INF/rxjava.properties",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/licenses/ASM",
                // Fixes issue running './gradlew connectedDebugAndroidTest' with clashing testing libraries.
                "**/attach_hotspot_windows.dll",
            )

            signingConfigs {
                maybeCreate("debug").apply {
                    storeFile = rootProject.file("debug.keystore")
                    storePassword = "debugkey"
                    keyAlias = "debugkey"
                    keyPassword = "debugkey"
                }

                if (canSignRelease) {
                    maybeCreate("release").apply {
                        storeFile = project.property("storeFile") as File
                        storePassword = project.property("storePassword") as String
                        keyAlias = project.property("keyAlias") as String
                        keyPassword = project.property("keyPassword") as String
                    }
                }
            }

            buildTypes {
                named("debug") {
                    isPseudoLocalesEnabled = true
                    enableUnitTestCoverage = false
                    enableAndroidTestCoverage = false
                    ext.set("alwaysUpdateBuildId", false)

                    buildConfigField("String", "SERVER_MAIN_URL", "\"https://refresh.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_API_URL", "\"https://api.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_CACHE_URL", "\"https://podcast-api.pocketcasts.net\"")
                    buildConfigField("String", "SEARCH_API_URL", "\"https://search.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_CACHE_HOST", "\"podcast-api.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_STATIC_URL", "\"https://static.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_SHARING_URL", "\"https://sharing.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_SHORT_URL", "\"https://pcast.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_SHORT_HOST", "\"pcast.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_WEB_PLAYER_HOST", "\"play.pocketcasts.net\"")
                    buildConfigField("String", "WEB_BASE_HOST", "\"pocketcasts.net\"")
                    buildConfigField("String", "SERVER_LIST_URL", "\"https://lists.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_LIST_HOST", "\"lists.pocketcasts.net\"")
                    buildConfigField("String", "SERVER_SHOW_NOTES_URLS", "\"https://shownotes.pocketcasts.net\"")
                    buildConfigField("String", "WEB_FEEDS_API_URL", "\"https://web-feeds-api.pocketcasts.net\"")
                }

                maybeCreate("debugProd").apply {
                    isPseudoLocalesEnabled = true
                    enableUnitTestCoverage = false
                    enableAndroidTestCoverage = false
                    ext.set("alwaysUpdateBuildId", false)

                    buildConfigField("boolean", "DEBUG", "true")
                }

                maybeCreate("prototype").apply {
                    buildConfigField("boolean", "IS_PROTOTYPE", "true")
                }
            }
        }

        dependencies {
            val coreLibraryDesugaring by configurations
            coreLibraryDesugaring(libs.desugar.jdk)
        }
    }

    plugins.withType<LibraryPlugin>().configureEach {
        configure<LibraryExtension> {
            buildTypes {
                named("release") {
                    isMinifyEnabled = false
                }
            }
        }
        dependencies {
            val lintChecks by configurations
            lintChecks(libs.security.lint)
            lintChecks(libs.wordpress.lint)
        }
    }

    plugins.withType<AppPlugin>().configureEach {
        configure<ApplicationExtension> {
            defaultConfig.versionCode = project.property("versionCode") as Int
            defaultConfig.versionName = project.property("versionName") as String

            lint(configureLint)

            buildTypes {
                named("debug") {
                    applicationIdSuffix = ".debug"

                    signingConfig = signingConfigs.getByName("debug")
                }

                maybeCreate("debugProd").apply {
                    isDebuggable = true
                    applicationIdSuffix = ".debug"

                    signingConfig = signingConfigs.getByName("debug")
                }

                maybeCreate("prototype").apply {
                    isMinifyEnabled = true
                    isShrinkResources = true
                    proguardFiles.addAll(
                        listOf(
                            getDefaultProguardFile("proguard-android-optimize.txt"),
                            rootProject.file("proguard-rules.pro"),
                            rootProject.file("proguard-rules-no-obfuscate.pro"),
                        ),
                    )

                    if (canSignRelease) {
                        signingConfig = signingConfigs.getByName("release")
                    }
                }

                named("release") {
                    if (canSignRelease) {
                        signingConfig = signingConfigs.getByName("release")
                    }

                    isMinifyEnabled = true
                    isShrinkResources = true
                    proguardFiles.addAll(
                        listOf(
                            getDefaultProguardFile("proguard-android-optimize.txt"),
                            rootProject.file("proguard-rules.pro"),
                        ),
                    )
                }
            }
        }

        // Without the upload key a release build still succeeds, unsigned, and only fails once something uploads it.
        tasks.matching { it.name.matches(Regex("package(Release|Prototype)(Bundle)?")) }.configureEach {
            doFirst {
                if (!canSignRelease) {
                    throw GradleException(
                        "The upload keystore or its credentials are missing, so this release build would not be signed. " +
                            "Please run `a8c-secrets decrypt` to apply secrets.",
                    )
                }
            }
        }

        // Set Gradle property 'au.com.shiftyjelly.pocketcasts.leakcanary=true' to enable Leak Canary.
        // You can do this using the gradle.properties file or any other available Gradle mechanism.
        // See: https://docs.gradle.org/current/userguide/build_environment.html#sec:project_properties
        if (properties["au.com.shiftyjelly.pocketcasts.leakcanary"]?.toString().toBoolean()) {
            dependencies {
                val implementation by configurations
                implementation(libs.leakcanary)
            }
        }
        dependencies {
            val lintChecks by configurations
            lintChecks(libs.security.lint)
            lintChecks(libs.wordpress.lint)
        }
    }

    plugins.withId(rootProject.libs.plugins.google.services.get().pluginId) {
        applyReleaseGoogleServicesJson()
    }
}

fun Project.applyReleaseGoogleServicesJson() {
    val decryptedGoogleServicesJson = File(gradle.extra["a8cSecretsDir"] as File, "google-services.json")
    val staleGoogleServicesJson = file("google-services.json")

    if (staleGoogleServicesJson.exists()) {
        val message = "$staleGoogleServicesJson predates the move out of the checkout. It is no longer read; delete it."
        // CI checkouts grow one of their own whenever a job builds a base revision that predates this
        // change, and nobody is there to delete it. Drop this branch once no supported base copies it.
        if (gradle.extra["isCi"] == true) {
            logger.warn(message)
        } else {
            throw GradleException(message)
        }
    }

    // The google-services plugin registers the task from an `onVariants` callback that AGP fires during
    // its own `afterEvaluate`. Configuration actions run in attachment order, so a rule attached while
    // this script evaluates runs before the plugin's and has its value overwritten; `afterEvaluate` puts
    // ours last.
    afterEvaluate {
        // `debug` and `debugProd` keep reading the files tracked under `src/`, which point at a separate Firebase project.
        tasks.withType<GoogleServicesTask>()
            .matching { it.name.matches(Regex("process(Release|Prototype)GoogleServices")) }
            .configureEach {
                googleServicesJsonFiles.set(listOf(decryptedGoogleServicesJson))
                doFirst {
                    if (!decryptedGoogleServicesJson.exists()) {
                        throw GradleException(
                            "$decryptedGoogleServicesJson is missing. " +
                                "Please run `a8c-secrets decrypt` to apply secrets.",
                        )
                    }
                }
            }
    }
}

fun Project.applyCommonSentryConfiguration() {
    val sentryAuthToken = providers.environmentVariable("SENTRY_AUTH_TOKEN").orNull?.trim()?.ifEmpty { null }

    extensions.getByType(SentryPluginExtension::class.java).apply {
        authToken = sentryAuthToken
        org = "a8c"

        val shouldUploadDebugFiles = System.getenv()["CI"].toBoolean() &&
            !project.properties["skipSentryProguardMappingUpload"]?.toString().toBoolean()
        includeProguardMapping = shouldUploadDebugFiles
        includeSourceContext = shouldUploadDebugFiles

        tracingInstrumentation.enabled = false
        autoInstallation.enabled = false
        includeDependenciesReport = false
        ignoredBuildTypes = setOf("debug", "debugProd", "prototype")
    }

    tasks.withType<SentryCliExecTask>().configureEach {
        doFirst {
            if (sentryAuthToken == null) {
                throw GradleException(
                    "SENTRY_AUTH_TOKEN is not set (or is blank). Export it to upload debug files to Sentry, " +
                        "or pass -PskipSentryProguardMappingUpload=true to skip the upload.",
                )
            }
        }
    }
}

tasks.register("aggregatedLintRelease") {
    group = "verification"
    description = "Run Lint tasks for application modules"

    dependsOn(":app:lintRelease", ":automotive:lintRelease", ":tv:lintRelease", ":wear:lintRelease")
}
