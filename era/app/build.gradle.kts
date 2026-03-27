plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    id("com.google.devtools.ksp")
}

android {
    namespace = "era"
    compileSdk = 35


    defaultConfig {
        applicationId = "era"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.9"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "version"
    productFlavors {
        create("blumotix") {
            dimension = "version"
            applicationIdSuffix = ".blumotix"
            versionNameSuffix = "-blumotix"
            resValue("string", "app_name", "Era - Blumotix")
        }
        create("schneider") {
            dimension = "version"
            applicationIdSuffix = ".schneider"
            versionNameSuffix = "-schneider"
            resValue("string", "app_name", "Era - Schneider")
        }
        create("big") {
            dimension = "version"
            applicationIdSuffix = ".big"
            versionNameSuffix = "-big"
            resValue("string", "app_name", "Era - BIG")
        }
    }


    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    lint {
        disable.add("NullSafeMutableLiveData")
        baseline = file("lint-baseline.xml")
    }
}



dependencies {
    val room_version = "2.8.1"

    implementation("androidx.room:room-runtime:$room_version")
    ksp("androidx.room:room-compiler:$room_version")
    implementation(libs.linphone)
    implementation(files("libs/libvlc-all-4.0.0-eap22.aar"))

    // https://mvnrepository.com/artifact/com.squareup.okhttp3/okhttp
    implementation("com.squareup.okhttp3:okhttp:3.2.0")
    implementation("io.github.rburgst:okhttp-digest:3.1.1")
    implementation ("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.webkit:webkit:1.13.0")
    implementation("com.github.angads25:toggle:1.1.0")
    implementation ("com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation ("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation ("com.google.android.flexbox:flexbox:3.0.0")
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)
    implementation (libs.androidx.datastore.core)
    implementation ("com.google.android.gms:play-services-location:21.3.0")
    //noinspection GradleDependency
    implementation("androidx.datastore:datastore-preferences:1.0.0")
    implementation(libs.androidx.compiler)
    implementation(libs.androidx.mediarouter)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)

}