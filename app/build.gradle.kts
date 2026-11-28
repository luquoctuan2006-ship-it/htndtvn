plugins {
    alias(libs.plugins.android.application)
}

    android {
    namespace = "com.example.hthngnhndintinvn"
        compileSdk {
            version = release(37)
        }

        defaultConfig {
      applicationId = "com.example.hthngnhndintinvn"
    minSdk = 24
    targetSdk = 37
    versionCode = 1
    versionName = "1.0"

      testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        viewBinding = true
    }

    androidResources {
        noCompress += "tflite"
    }

    buildTypes {
          release {
              optimization {
                  enable = true
                  packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
              }
          }
      }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_11
            targetCompatibility = JavaVersion.VERSION_11
        }
    }

  dependencies {
      implementation(libs.activity.ktx)
      implementation(libs.appcompat)
      implementation(libs.constraintlayout)
      implementation(libs.material)
      implementation(libs.camera.core)
      implementation(libs.camera.camera2)
      implementation(libs.camera.lifecycle)
      implementation(libs.camera.view)
      implementation(libs.recyclerview)
      // Chạy model .tflite trên điện thoại (LiteRT, tên mới của TensorFlow Lite; có sẵn trên Google Maven)
      implementation("com.google.ai.edge.litert:litert:1.4.2")
      testImplementation(libs.junit)
      androidTestImplementation(libs.espresso.core)
      androidTestImplementation(libs.ext.junit)
  }