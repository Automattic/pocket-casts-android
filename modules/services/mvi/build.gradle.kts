plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "au.com.shiftyjelly.pocketcasts.mvi"
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    api(libs.coroutines.core)
    api(libs.lifecycle.viewmodel)

    implementation(libs.timber)

    testImplementation(libs.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.turbine)

    testImplementation(projects.modules.services.sharedtest)
}
