plugins {
    id("com.android.application")
}

android {
    namespace = "com.dagu.statusbarnotifycounter"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dagu.statusbarnotifycounter"
        minSdk = 35
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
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
