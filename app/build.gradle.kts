import java.util.Properties

plugins {
    id("com.android.application")
}

val signingProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.dagu.statusbarnotifycounter"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dagu.statusbarnotifycounter"
        minSdk = 35
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1"
    }

    signingConfigs {
        create("release") {
            signingProperties.getProperty("RELEASE_STORE_FILE")?.let {
                storeFile = file(it)
            }
            storePassword = signingProperties.getProperty("RELEASE_STORE_PASSWORD")
            keyAlias = signingProperties.getProperty("RELEASE_KEY_ALIAS")
            keyPassword = signingProperties.getProperty("RELEASE_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
        }
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencies {
    implementation(project(":xposed-api-101"))
    compileOnly("io.github.libxposed:api:101.0.1")
}
