# FairSplit — KMP + Compose Multiplatform Architecture Blueprint & Starter Guide

A production-tested Kotlin Multiplatform (KMP) + Compose Multiplatform blueprint extracted directly from the FairSplit repository (`shared`, `androidApp`, and `gradle/libs.versions.toml`).

---

## 1. Exact Tech Stack & Version Catalog

### 1.1 Libraries & Plugins Grouped by Layer

Source: [`gradle/libs.versions.toml`](gradle/libs.versions.toml)

#### Core Kotlin, Build & Serialization
| Layer | Dependency / Plugin | Version | Artifact / ID |
|---|---|---|---|
| Kotlin Multiplatform | `kotlinMultiplatform` plugin | `2.4.20` | `org.jetbrains.kotlin.multiplatform` |
| Android App / KMP Lib | `androidApplication` / `androidMultiplatformLibrary` | `9.0.1` | `com.android.application` / `com.android.kotlin.multiplatform.library` |
| Coroutines | `kotlinx-coroutines-core` | `1.10.1` | `org.jetbrains.kotlinx:kotlinx-coroutines-core` |
| Serialization | `kotlinx-serialization-json` + plugin | `1.7.3` (`2.4.20` plugin) | `org.jetbrains.kotlinx:kotlinx-serialization-json` |
| Logging | `napier` | `2.7.1` | `io.github.aakira:napier` |

#### UI, Compose Multiplatform & Navigation (`commonMain`)
| Layer | Dependency | Version | Artifact |
|---|---|---|---|
| Compose Multiplatform | `composeMultiplatform` + `composeCompiler` | `1.11.1` / `2.4.20` | `org.jetbrains.compose` |
| Material 3 | `compose-material3` | `1.11.0-alpha07` | `org.jetbrains.compose.material3:material3` |
| Lifecycle | `androidx-lifecycle-viewmodelCompose` / `runtimeCompose` | `2.11.0-beta01` | `org.jetbrains.androidx.lifecycle:*` |
| Navigation & ScreenModels | Voyager (`navigator`, `screenmodel`, `bottom-sheet-navigator`, `tab-navigator`, `transitions`, `koin`) | `1.1.0-beta02` | `cafe.adriel.voyager:voyager-*` |
| Image Loading | `coil-compose`, `coil-network-ktor3` | `3.1.0` | `io.coil-kt.coil3:*` |
| QR Generation | `qrcode-kotlin` | `4.5.0` | `io.github.g0dkar:qrcode-kotlin` |

#### Dependency Injection (`commonMain`)
| Layer | Dependency | Version | Artifact |
|---|---|---|---|
| DI Core | `koin-core` | `3.5.6` | `io.insert-koin:koin-core` |
| Compose DI | `koin-compose` | `1.1.5` | `io.insert-koin:koin-compose` |

#### Networking & Local Persistence (`commonMain`, `androidMain`, `iosMain`)
| Layer | Dependency | Version | Artifact |
|---|---|---|---|
| HTTP + WebSockets | `ktor-client-core`, `content-negotiation`, `logging`, `websockets`, `ktor-serialization-kotlinx-json` | `3.0.3` | `io.ktor:ktor-*` |
| Android HTTP Engine | `ktor-client-okhttp` (`androidMain`) | `3.0.3` | `io.ktor:ktor-client-okhttp` |
| iOS HTTP Engine | `ktor-client-darwin` (`iosMain`) | `3.0.3` | `io.ktor:ktor-client-darwin` |
| Key-Value Disk Cache | `multiplatform-settings-no-arg` | `1.3.0` | `com.russhwolf:multiplatform-settings-no-arg` |

#### Android Platform Capabilities (`androidMain` & `androidApp`)
| Layer | Dependency | Version | Artifact |
|---|---|---|---|
| AndroidX Core / Activity | `androidx-core-ktx`, `androidx-activity-compose`, `androidx-appcompat` | `1.15.0` / `1.13.0` / `1.8.0` | `androidx.*` |
| Auth & Push | `play-services-auth`, `firebase-auth`, `firebase-messaging`, `google-services` | `21.3.0` / `23.2.0` / `24.1.0` / `4.4.2` | `com.google.*` |
| Camera & Scanning | `camerax-*` (`core`, `camera2`, `lifecycle`, `view`), `mlkit-barcode-scanning` | `1.4.2` / `17.3.0` | `androidx.camera:*` / `com.google.mlkit:barcode-scanning` |
| On-Device OCR | `play-services-mlkit-text-recognition` (Play Services dynamic model) | `19.0.1` | `com.google.android.gms:play-services-mlkit-text-recognition` |
| On-Device LLM | `mediapipe-tasks-genai` (runtime only; `.task` model downloaded on-demand) | `0.10.35` | `com.google.mediapipe:tasks-genai` |

#### Testing (`commonTest`)
| Layer | Dependency | Version | Artifact |
|---|---|---|---|
| Assertions | `kotlin-test` | `2.4.20` | `org.jetbrains.kotlin:kotlin-test` |
| Coroutines Test | `kotlinx-coroutines-test` | `1.10.1` | `org.jetbrains.kotlinx:kotlinx-coroutines-test` |

---

### 1.2 Full `gradle/libs.versions.toml`

```toml
[versions]
agp = "9.0.1"
android-compileSdk = "36"
android-minSdk = "24"
android-targetSdk = "36"
androidx-activity = "1.13.0"
androidx-appcompat = "1.8.0"
androidx-core = "1.15.0"
androidx-espresso = "3.7.0"
androidx-lifecycle = "2.11.0-beta01"
androidx-testExt = "1.3.0"
composeMultiplatform = "1.11.1"
junit = "4.13.2"
kotlin = "2.4.20"
material3 = "1.11.0-alpha07"
kotlinx-coroutines = "1.10.1"
kotlinx-serialization = "1.7.3"
multiplatformSettingsNoArg = "1.3.0"
koin = "3.5.6"
koinCompose = "1.1.5"
napier = "2.7.1"
ktor = "3.0.3"
playServicesAuth = "21.3.0"
firebaseAuth = "23.2.0"
googleServices = "4.4.2"
firebaseMessaging = "24.1.0"
qrcodeKotlin = "4.5.0"
mlkitBarcode = "17.3.0"
camerax = "1.4.2"
playServicesMlkitTextRecognition = "19.0.1"
mediapipeTasksGenai = "0.10.35"

[libraries]
play-services-auth = { module = "com.google.android.gms:play-services-auth", version.ref = "playServicesAuth" }
firebase-auth = { module = "com.google.firebase:firebase-auth", version.ref = "firebaseAuth" }
multiplatform-settings-no-arg = { module = "com.russhwolf:multiplatform-settings-no-arg", version.ref = "multiplatformSettingsNoArg" }
kotlinx-serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "kotlinx-serialization" }
napier = { module = "io.github.aakira:napier", version.ref = "napier" }
kotlinx-coroutines-core = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-core", version.ref = "kotlinx-coroutines" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "kotlinx-coroutines" }
koin-core = { module = "io.insert-koin:koin-core", version.ref = "koin" }
koin-compose = { module = "io.insert-koin:koin-compose", version.ref = "koinCompose" }
kotlin-test = { module = "org.jetbrains.kotlin:kotlin-test", version.ref = "kotlin" }
kotlin-testJunit = { module = "org.jetbrains.kotlin:kotlin-test-junit", version.ref = "kotlin" }
junit = { module = "junit:junit", version.ref = "junit" }
androidx-core-ktx = { module = "androidx.core:core-ktx", version.ref = "androidx-core" }
androidx-testExt-junit = { module = "androidx.test.ext:junit", version.ref = "androidx-testExt" }
androidx-espresso-core = { module = "androidx.test.espresso:espresso-core", version.ref = "androidx-espresso" }
androidx-appcompat = { module = "androidx.appcompat:appcompat", version.ref = "androidx-appcompat" }
androidx-activity-compose = { module = "androidx.activity:activity-compose", version.ref = "androidx-activity" }
compose-uiTooling = { module = "org.jetbrains.compose.ui:ui-tooling", version.ref = "composeMultiplatform" }
androidx-lifecycle-viewmodelCompose = { module = "org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "androidx-lifecycle" }
androidx-lifecycle-runtimeCompose = { module = "org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose", version.ref = "androidx-lifecycle" }
compose-runtime = { module = "org.jetbrains.compose.runtime:runtime", version.ref = "composeMultiplatform" }
compose-foundation = { module = "org.jetbrains.compose.foundation:foundation", version.ref = "composeMultiplatform" }
compose-material3 = { module = "org.jetbrains.compose.material3:material3", version.ref = "material3" }
compose-ui = { module = "org.jetbrains.compose.ui:ui", version.ref = "composeMultiplatform" }
compose-components-resources = { module = "org.jetbrains.compose.components:components-resources", version.ref = "composeMultiplatform" }
compose-uiToolingPreview = { module = "org.jetbrains.compose.ui:ui-tooling-preview", version.ref = "composeMultiplatform" }

# Networking (Ktor 3.0.3)
ktor-client-core = { module = "io.ktor:ktor-client-core", version.ref = "ktor" }
ktor-client-android = { module = "io.ktor:ktor-client-android", version.ref = "ktor" }
ktor-client-okhttp = { module = "io.ktor:ktor-client-okhttp", version.ref = "ktor" }
ktor-client-darwin = { module = "io.ktor:ktor-client-darwin", version.ref = "ktor" }
ktor-client-content-negotiation = { module = "io.ktor:ktor-client-content-negotiation", version.ref = "ktor" }
ktor-client-logging = { module = "io.ktor:ktor-client-logging", version.ref = "ktor" }
ktor-client-websockets = { module = "io.ktor:ktor-client-websockets", version.ref = "ktor" }
ktor-serialization-kotlinx-json = { module = "io.ktor:ktor-serialization-kotlinx-json", version.ref = "ktor" }

# Firebase
firebase-messaging = { module = "com.google.firebase:firebase-messaging", version.ref = "firebaseMessaging" }

# QR Code
qrcode-kotlin = { module = "io.github.g0dkar:qrcode-kotlin", version.ref = "qrcodeKotlin" }

# CameraX + ML Kit + MediaPipe (Android only)
mlkit-barcode-scanning = { module = "com.google.mlkit:barcode-scanning", version.ref = "mlkitBarcode" }
play-services-mlkit-text-recognition = { module = "com.google.android.gms:play-services-mlkit-text-recognition", version.ref = "playServicesMlkitTextRecognition" }
mediapipe-tasks-genai = { module = "com.google.mediapipe:tasks-genai", version.ref = "mediapipeTasksGenai" }
camerax-core = { module = "androidx.camera:camera-core", version.ref = "camerax" }
camerax-camera2 = { module = "androidx.camera:camera-camera2", version.ref = "camerax" }
camerax-lifecycle = { module = "androidx.camera:camera-lifecycle", version.ref = "camerax" }
camerax-view = { module = "androidx.camera:camera-view", version.ref = "camerax" }

# Image Loading (Coil 3 Multiplatform)
coil-compose = { module = "io.coil-kt.coil3:coil-compose", version = "3.1.0" }
coil-network-ktor3 = { module = "io.coil-kt.coil3:coil-network-ktor3", version = "3.1.0" }

[plugins]
androidApplication = { id = "com.android.application", version.ref = "agp" }
androidMultiplatformLibrary = { id = "com.android.kotlin.multiplatform.library", version.ref = "agp" }
composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "composeMultiplatform" }
composeCompiler = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlinMultiplatform = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
kotlinxSerialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
googleServices = { id = "com.google.gms.google-services", version.ref = "googleServices" }
```

---

### 1.3 Gradle Configuration (`shared/build.gradle.kts` & `androidApp/build.gradle.kts`)

#### `shared/build.gradle.kts`
```kotlin
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinxSerialization)
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    android {
       namespace = "com.cybernerd404.fairsplit.shared"
       compileSdk = libs.versions.android.compileSdk.get().toInt()
       minSdk = libs.versions.android.minSdk.get().toInt()

       compilerOptions {
           jvmTarget = JvmTarget.JVM_11
       }
       androidResources {
           enable = true
       }
       withHostTest {
           isIncludeAndroidResources = true
       }
       withDeviceTestBuilder {
           sourceSetTreeName = "test"
       }.configure {
           instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
       }
    }

    sourceSets {
        androidMain.dependencies {
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.compose.uiTooling)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.core.ktx)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.firebase.messaging)
            implementation(libs.play.services.auth)
            implementation(libs.firebase.auth)
            implementation(libs.mlkit.barcode.scanning)
            implementation(libs.play.services.mlkit.text.recognition)
            implementation(libs.mediapipe.tasks.genai)
            implementation(libs.camerax.core)
            implementation(libs.camerax.camera2)
            implementation(libs.camerax.lifecycle)
            implementation(libs.camerax.view)
        }
        commonMain.dependencies {
            val voyagerVersion = "1.1.0-beta02"

            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(compose.material)
            implementation(compose.materialIconsExtended)

            implementation(libs.napier)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.multiplatform.settings.no.arg)
            implementation(libs.koin.core)
            implementation(libs.koin.compose)

            // Ktor 3.0.3
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.client.logging)
            implementation(libs.ktor.client.websockets)
            implementation(libs.ktor.serialization.kotlinx.json)

            // Coil 3
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)

            // QR Code
            implementation(libs.qrcode.kotlin)

            // Voyager Navigation + ScreenModel
            implementation("cafe.adriel.voyager:voyager-navigator:${voyagerVersion}")
            implementation("cafe.adriel.voyager:voyager-screenmodel:${voyagerVersion}")
            implementation("cafe.adriel.voyager:voyager-bottom-sheet-navigator:${voyagerVersion}")
            implementation("cafe.adriel.voyager:voyager-tab-navigator:${voyagerVersion}")
            implementation("cafe.adriel.voyager:voyager-transitions:${voyagerVersion}")
            implementation("cafe.adriel.voyager:voyager-koin:${voyagerVersion}")
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

dependencies {
    androidRuntimeClasspath(libs.compose.uiTooling)
}

tasks.configureEach {
    if (name == "syncComposeResourcesForIos") {
        enabled = false
    }
}
```

#### `androidApp/build.gradle.kts`
```kotlin
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.googleServices)
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.firebase.messaging)
    implementation(libs.play.services.auth)
    implementation(libs.firebase.auth)
    implementation(libs.compose.uiToolingPreview)
    debugImplementation(libs.compose.uiTooling)
}

android {
    namespace = "com.cybernerd404.fairsplit"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.cybernerd404.fairsplit"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}
```

---

## 2. Package & Clean Architecture Directory Structure

Root package: `com.cybernerd404.fairsplit`

```text
FairSplit/
├── androidApp/src/main/kotlin/com/cybernerd404/fairsplit/
│   ├── MainActivity.kt                        # ComponentActivity + edge-to-edge + AppContextHolder.init(this) + DeepLink handler
│   └── FairSplitFirebaseMessagingService.kt   # FCM push service
│
└── shared/src/
    ├── commonMain/kotlin/com/cybernerd404/fairsplit/
    │   ├── App.kt                             # Root @Composable: Napier init, KoinApplication/KoinContext, Theme, Voyager Navigator
    │   ├── Platform.kt                        # expect fun getPlatform(): Platform
    │   │
    │   ├── data/
    │   │   ├── local/
    │   │   │   ├── LocalDatabase.kt           # multiplatform-settings JSON persistence + Outbox queue + InMemorySettings fallback
    │   │   │   ├── MockDataProvider.kt        # In-memory reactive store (MutableStateFlow) hydrated from LocalDatabase
    │   │   │   ├── SyncOutboxItem.kt          # OutboxAction enum & SyncOutboxItem queue entity
    │   │   │   └── TokenStorage.kt            # Auth JWT access/refresh token storage
    │   │   ├── remote/
    │   │   │   ├── ApiConfig.kt               # Base URLs, WSS URLs, endpoint builders, local/prod toggle
    │   │   │   ├── datasource/
    │   │   │   │   ├── RemoteAuthDataSource.kt
    │   │   │   │   ├── RemoteDataSources.kt   # Shared interfaces / API response wrappers
    │   │   │   │   ├── RemoteHealthDataSource.kt
    │   │   │   │   ├── RemoteSyncDataSource.kt # Sync REST endpoints (epics, expenses, transactions, activities, AI, upload)
    │   │   │   │   └── RemoteUserDataSourceImpl.kt
    │   │   │   ├── dto/                       # *Dto.kt + toDomain() / toDto() mappers
    │   │   │   │   ├── ActivityDto.kt
    │   │   │   │   ├── AiDtos.kt
    │   │   │   │   ├── AuthDtos.kt
    │   │   │   │   ├── DeviceRegistrationDto.kt
    │   │   │   │   ├── EpicDto.kt
    │   │   │   │   ├── ExpenseDto.kt
    │   │   │   │   ├── MemberDto.kt
    │   │   │   │   ├── SettlementDto.kt
    │   │   │   │   ├── TransactionDto.kt
    │   │   │   │   └── UserProfileDto.kt
    │   │   │   └── realtime/
    │   │   │       └── RealtimeDataSource.kt  # Ktor WebSocket client with exponential backoff & CONNECTED coalescing
    │   │   ├── repository/                    # Offline-first *RepositoryImpl implementations
    │   │   │   ├── ActivityRepositoryImpl.kt
    │   │   │   ├── AuthRepositoryImpl.kt
    │   │   │   ├── EpicRepositoryImpl.kt
    │   │   │   ├── ExpenseRepositoryImpl.kt
    │   │   │   ├── TransactionRepositoryImpl.kt
    │   │   │   └── UserRepositoryImpl.kt
    │   │   ├── sync/
    │   │   │   └── OutboxSyncManager.kt       # Mutex-guarded strict FIFO outbox processor & UUID self-healing remapper
    │   │   └── utils/
    │   │       ├── DataResource.kt            # ResourceState (INITIAL/LOADING/SUCCESS/ERROR) wrapper
    │   │       ├── DateTimeUtils.kt           # expect time/date/millis helpers
    │   │       ├── UuidUtils.kt               # Pure KMP UUID v4 generator & validator
    │   │       └── safeApiCall.kt             # Coroutine try/catch wrapper returning DataResource<T>
    │   │
    │   ├── domain/
    │   │   ├── ai/
    │   │   │   ├── AiModule.kt                # expect val aiModule: Module
    │   │   │   ├── LlmJsonSanitizer.kt        # Markdown fence & prose JSON extractor
    │   │   │   ├── LocalExpenseLlmEngine.kt   # LocalModelState + expect/interface for on-device LLM
    │   │   │   └── OfflineReceiptHeuristicParser.kt # Deterministic OCR/voice regex parser & grounding validator
    │   │   ├── auth/
    │   │   │   ├── GoogleAuthManager.kt       # expect val googleAuthModule + interface
    │   │   │   └── OtpProvider.kt
    │   │   ├── deeplink/
    │   │   │   └── DeepLinkManager.kt
    │   │   ├── engine/
    │   │   │   └── ExpenseCalculationEngine.kt # Integer-paise share splitting, balances, greedy debt settlement
    │   │   ├── model/                         # Pure Kotlin @Serializable domain models
    │   │   │   ├── ActivityEntry.kt, AiExpenseParseResult.kt, CategoryBreakdown.kt
    │   │   │   ├── Epic.kt, Expense.kt, Member.kt, Money.kt
    │   │   │   ├── Settlement.kt, SyncStatus.kt, Transaction.kt, UserProfile.kt
    │   │   ├── notification/
    │   │   │   └── PushNotificationManager.kt # expect val notificationModule + interface
    │   │   ├── repository/                    # *Repository interfaces returning DataResource<T> / Flow<T>
    │   │   └── usecase/                       # Single-purpose *UseCase classes (`operator fun invoke`)
    │   │
    │   ├── di/
    │   │   ├── AppModule.kt                   # Aggregates all Koin modules into appModule()
    │   │   ├── NetworkModule.kt               # HttpClient + DataSources + TokenStorage
    │   │   ├── RepositoryModule.kt            # OutboxSyncManager + Repositories
    │   │   ├── UseCaseModule.kt               # Factory bindings for all UseCases
    │   │   └── ViewModelModule.kt             # Single/factory/parameterized bindings for Voyager ScreenModels
    │   │
    │   ├── presentation/
    │   │   ├── components/                    # Reusable UI + expect Composable hooks
    │   │   │   ├── MediaPicker.kt, PlatformImageView.kt, QrBitmapDecoder.kt, QrScanner.kt
    │   │   │   ├── ReceiptTextExtractor.kt, ShareLauncher.kt, VoiceInputRecognizer.kt
    │   │   │   └── AppBackground.kt, StatusBadge.kt, UserAvatar.kt, SettleUpModal.kt, ...
    │   │   ├── auth/                          # AuthScreen, ProfileSetupScreen, AuthViewModel, ProfileSetupViewModel
    │   │   ├── epics/                         # EpicsTab, EpicsViewModel, create/*, detail/*
    │   │   ├── expense/                       # add/AddExpenseScreen + ViewModel, detail/ExpenseDetailScreen + ViewModel
    │   │   ├── home/                          # HomeTab, HomeViewModel
    │   │   ├── main/                          # MainScreen (Voyager TabNavigator)
    │   │   ├── onboarding/                    # LandingOnboardingScreen
    │   │   ├── settings/                      # SettingsTab, SettingsViewModel, EditProfileModal
    │   │   ├── splash/                        # SplashScreen (triggers OutboxSyncManager + health check)
    │   │   └── transactions/                  # TransactionsTab, TransactionsViewModel, detail/*
    │   └── theme/
    │       ├── Color.kt
    │       └── Theme.kt
    │
    ├── androidMain/kotlin/com/cybernerd404/fairsplit/
    │   ├── AppContextHolder.kt                # Global applicationContext holder initialized in MainActivity
    │   ├── Platform.android.kt
    │   ├── auth/AndroidGoogleAuthManager.kt
    │   ├── data/utils/DateTimeUtils.android.kt
    │   ├── domain/ai/AndroidLocalExpenseLlmEngine.kt
    │   ├── notification/AndroidPushNotificationManager.kt
    │   └── presentation/components/*.android.kt # MediaPicker, PlatformImageView, Qr*, ReceiptTextExtractor, ShareLauncher, VoiceInputRecognizer
    │
    └── iosMain/kotlin/com/cybernerd404/fairsplit/
        ├── MainViewController.kt              # ComposeUIViewController { App() }
        ├── Platform.ios.kt
        ├── auth/IosGoogleAuthManager.kt
        ├── data/utils/DateTimeUtils.ios.kt
        ├── domain/ai/LocalExpenseLlmEngine.ios.kt
        ├── notification/IosPushNotificationManager.kt
        └── presentation/components/*.ios.kt
```

### Naming Conventions
- **DTOs & Mappers**: `*Dto.kt` in `data/remote/dto/` containing `toDomain()` member methods and top-level `DomainModel.toDto()` extensions.
- **Repositories**: Interface `<Feature>Repository` in `domain/repository/` returning `DataResource<T>` (or `Flow<T>` for reactive observation); implementation `<Feature>RepositoryImpl` in `data/repository/`.
- **Use Cases**: `<Action><Feature>UseCase` in `domain/usecase/` exposing `suspend operator fun invoke(...)` (or `operator fun invoke(...)` for `Flow`).
- **ViewModels**: `<Screen>ViewModel` implementing Voyager's `ScreenModel` (using `screenModelScope`).
- **Platform Implementations**:
  - Interfaces / `expect` declarations in `commonMain` named `<Capability>.kt`.
  - Platform `actual` files suffixed with `.android.kt` / `.ios.kt` (or prefixed `Android*` / `Ios*` for Koin-injected classes).

---

## 3. Core Custom Primitives & Base Utilities (Copy-Paste Code)

### 3.1 `DataResource<T>` & `safeApiCall`

Files:
- `shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/data/utils/DataResource.kt`
- `shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/data/utils/safeApiCall.kt`

```kotlin
package com.cybernerd404.fairsplit.data.utils

data class DataResource<out T>(
    var resourceState: ResourceState,
    val data: T?,
    val error: Throwable?,
    val loadingPercentage: Int? = null,
) {
    companion object {
        fun <T> initial(data: T? = null): DataResource<T> {
            return DataResource(ResourceState.INITIAL, data, null)
        }

        fun <T> loading(percentage: Int? = null, data: T? = null): DataResource<T> {
            return DataResource(ResourceState.LOADING, data, null, percentage)
        }

        fun <T> success(data: T): DataResource<T> {
            return DataResource(ResourceState.SUCCESS, data, null)
        }

        fun <T> error(error: Throwable?, data: T? = null): DataResource<T> {
            return DataResource(ResourceState.ERROR, data, error)
        }
    }

    fun isLoading() = resourceState == ResourceState.LOADING
    fun isSuccess() = resourceState == ResourceState.SUCCESS
    fun isError() = resourceState == ResourceState.ERROR
}

enum class ResourceState {
    INITIAL,
    LOADING,
    SUCCESS,
    ERROR,
}
```

```kotlin
package com.cybernerd404.fairsplit.data.utils

suspend fun <T> safeApiCall(apiCall: suspend () -> T): DataResource<T> {
    return try {
        val result = apiCall()
        DataResource.success(result)
    } catch (throwable: Throwable) {
        DataResource.error(throwable)
    }
}
```

---

### 3.2 `expect` / `actual` Platform Abstractions

#### A. `Platform` (`Platform.kt`, `Platform.android.kt`, `Platform.ios.kt`)
```kotlin
// shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/Platform.kt
package com.cybernerd404.fairsplit

interface Platform {
    val name: String
    val isEmulator: Boolean get() = false
}

expect fun getPlatform(): Platform
```

```kotlin
// shared/src/androidMain/kotlin/com/cybernerd404/fairsplit/Platform.android.kt
package com.cybernerd404.fairsplit

import android.os.Build

class AndroidPlatform : Platform {
    override val name: String = "Android ${Build.VERSION.SDK_INT}"
    override val isEmulator: Boolean = (
        (Build.FINGERPRINT ?: "").startsWith("generic")
        || (Build.FINGERPRINT ?: "").startsWith("unknown")
        || (Build.MODEL ?: "").contains("google_sdk")
        || (Build.MODEL ?: "").contains("Emulator")
        || (Build.MODEL ?: "").contains("Android SDK built for x86")
        || (Build.MANUFACTURER ?: "").contains("Genymotion")
        || ((Build.BRAND ?: "").startsWith("generic") && (Build.DEVICE ?: "").startsWith("generic"))
        || "google_sdk" == Build.PRODUCT
        || (Build.HARDWARE ?: "").contains("goldfish")
        || (Build.HARDWARE ?: "").contains("ranchu")
    )
}

actual fun getPlatform(): Platform = AndroidPlatform()
```

```kotlin
// shared/src/iosMain/kotlin/com/cybernerd404/fairsplit/Platform.ios.kt
package com.cybernerd404.fairsplit

import platform.Foundation.NSProcessInfo
import platform.UIKit.UIDevice

class IOSPlatform: Platform {
    override val name: String = UIDevice.currentDevice.systemName() + " " + UIDevice.currentDevice.systemVersion
    override val isEmulator: Boolean
        get() = NSProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"] != null ||
                NSProcessInfo.processInfo.environment["SIMULATOR_UDID"] != null
}

actual fun getPlatform(): Platform = IOSPlatform()
```

#### B. `DateTimeUtils` & `UuidUtils` (`commonMain`, `androidMain`, `iosMain`)
```kotlin
// shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/data/utils/DateTimeUtils.kt
package com.cybernerd404.fairsplit.data.utils

expect fun getCurrentFormattedTime(): String
expect fun getCurrentFormattedDate(): String
expect fun getCurrentTimestamp(): String
expect fun currentTimeMillis(): Long
```

```kotlin
// shared/src/androidMain/kotlin/com/cybernerd404/fairsplit/data/utils/DateTimeUtils.android.kt
package com.cybernerd404.fairsplit.data.utils

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

actual fun getCurrentFormattedTime(): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

actual fun getCurrentFormattedDate(): String =
    SimpleDateFormat("d MMM", Locale.getDefault()).format(Date())

actual fun getCurrentTimestamp(): String =
    SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date())

actual fun currentTimeMillis(): Long = System.currentTimeMillis()
```

```kotlin
// shared/src/iosMain/kotlin/com/cybernerd404/fairsplit/data/utils/DateTimeUtils.ios.kt
package com.cybernerd404.fairsplit.data.utils

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

actual fun getCurrentFormattedTime(): String = NSDateFormatter().apply {
    dateFormat = "h:mm a"
    locale = NSLocale.currentLocale
}.stringFromDate(NSDate())

actual fun getCurrentFormattedDate(): String = NSDateFormatter().apply {
    dateFormat = "d MMM"
    locale = NSLocale.currentLocale
}.stringFromDate(NSDate())

actual fun getCurrentTimestamp(): String = NSDateFormatter().apply {
    dateFormat = "d MMM, h:mm a"
    locale = NSLocale.currentLocale
}.stringFromDate(NSDate())

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
actual fun currentTimeMillis(): Long = platform.posix.time(null) * 1000L
```

```kotlin
// shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/data/utils/UuidUtils.kt
package com.cybernerd404.fairsplit.data.utils

import kotlin.random.Random

private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

fun isValidUuid(value: String?): Boolean {
    if (value.isNullOrBlank()) return false
    return UUID_REGEX.matches(value.trim())
}

fun generateUuidV4(): String {
    val bytes = Random.nextBytes(16)
    bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()

    val hex = CharArray(36)
    val digits = "0123456789abcdef"
    var charIdx = 0
    for (i in 0 until 16) {
        if (i == 4 || i == 6 || i == 8 || i == 10) {
            hex[charIdx++] = '-'
        }
        val b = bytes[i].toInt() and 0xFF
        hex[charIdx++] = digits[b ushr 4]
        hex[charIdx++] = digits[b and 0x0F]
    }
    return hex.concatToString()
}
```

#### C. `LocalDatabase` + `InMemorySettings` (`shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/data/local/LocalDatabase.kt`)
Key design pattern: wraps `com.russhwolf.settings.Settings` with `kotlinx.serialization` JSON persistence, an `InMemorySettings` fallback so JVM host tests run without Android `Context`, and `overrideSettingsForTest(...)` for deterministic test isolation.

```kotlin
class InMemorySettings : Settings {
    private val map = mutableMapOf<String, Any>()
    override val keys: Set<String> get() = map.keys.toSet()
    override val size: Int get() = map.size
    override fun clear() = map.clear()
    override fun remove(key: String) { map.remove(key) }
    override fun hasKey(key: String): Boolean = map.containsKey(key)

    override fun putInt(key: String, value: Int) { map[key] = value }
    override fun getInt(key: String, defaultValue: Int): Int = map[key] as? Int ?: defaultValue
    override fun getIntOrNull(key: String): Int? = map[key] as? Int

    override fun putLong(key: String, value: Long) { map[key] = value }
    override fun getLong(key: String, defaultValue: Long): Long = map[key] as? Long ?: defaultValue
    override fun getLongOrNull(key: String): Long? = map[key] as? Long

    override fun putString(key: String, value: String) { map[key] = value }
    override fun getString(key: String, defaultValue: String): String = map[key] as? String ?: defaultValue
    override fun getStringOrNull(key: String): String? = map[key] as? String

    override fun putFloat(key: String, value: Float) { map[key] = value }
    override fun getFloat(key: String, defaultValue: Float): Float = map[key] as? Float ?: defaultValue
    override fun getFloatOrNull(key: String): Float? = map[key] as? Float

    override fun putDouble(key: String, value: Double) { map[key] = value }
    override fun getDouble(key: String, defaultValue: Double): Double = map[key] as? Double ?: defaultValue
    override fun getDoubleOrNull(key: String): Double? = map[key] as? Double

    override fun putBoolean(key: String, value: Boolean) { map[key] = value }
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = map[key] as? Boolean ?: defaultValue
    override fun getBooleanOrNull(key: String): Boolean? = map[key] as? Boolean
}

object LocalDatabase {
    private var testSettingsOverride: Settings? = null
    private val defaultSettings: Settings by lazy {
        try {
            Settings()
        } catch (_: Throwable) {
            InMemorySettings()
        }
    }
    private val settings: Settings
        get() = testSettingsOverride ?: defaultSettings

    fun overrideSettingsForTest(customSettings: Settings?) {
        testSettingsOverride = customSettings
    }
    // ... JSON-serialized save/get helpers for Epics, Expenses, Outbox, Auth, UserProfile
}
```

#### D. `VoiceInputRecognizer` (`VoiceInputRecognizer.kt`, `.android.kt`, `.ios.kt`)
```kotlin
// shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/presentation/components/VoiceInputRecognizer.kt
package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.runtime.Composable

interface VoiceInputRecognizerState {
    val isListening: Boolean
    val partialText: String
    fun startListening(onResult: (String) -> Unit, onError: ((String) -> Unit)? = null)
    fun stopListening()
}

@Composable
expect fun rememberVoiceInputRecognizer(): VoiceInputRecognizerState
```

- **Android** ([`VoiceInputRecognizer.android.kt`](shared/src/androidMain/kotlin/com/cybernerd404/fairsplit/presentation/components/VoiceInputRecognizer.android.kt)): wraps `android.speech.SpeechRecognizer` + `ActivityResultContracts.RequestPermission()` (`RECORD_AUDIO`), handles `DisposableEffect` cleanup, and streams partial results.
- **iOS** ([`VoiceInputRecognizer.ios.kt`](shared/src/iosMain/kotlin/com/cybernerd404/fairsplit/presentation/components/VoiceInputRecognizer.ios.kt)): returns a stub `VoiceInputRecognizerState` notifying via `onError` until `SFSpeechRecognizer` is enabled.

#### E. `ReceiptTextExtractor` (`ReceiptTextExtractor.kt`, `.android.kt`, `.ios.kt`)
```kotlin
// shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/presentation/components/ReceiptTextExtractor.kt
package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.runtime.Composable

interface ReceiptTextExtractor {
    suspend fun extractText(imageUriOrPath: String): String
}

@Composable
expect fun rememberReceiptTextExtractor(): ReceiptTextExtractor
```

- **Android** ([`ReceiptTextExtractor.android.kt`](shared/src/androidMain/kotlin/com/cybernerd404/fairsplit/presentation/components/ReceiptTextExtractor.android.kt)): uses Google Play Services ML Kit `TextRecognition` (`InputImage.fromFilePath`), plus `reconstructReceiptRows(visionText)` to cluster `Text.Line` bounding boxes and handle rotated receipts so multi-column labels & prices remain on the same line.
- **iOS** ([`ReceiptTextExtractor.ios.kt`](shared/src/iosMain/kotlin/com/cybernerd404/fairsplit/presentation/components/ReceiptTextExtractor.ios.kt)): returns `""` (falls back to Vision / Cloud upload).

#### F. `LocalExpenseLlmEngine` (`LocalExpenseLlmEngine.kt`, `AiModule.kt`, `AndroidLocalExpenseLlmEngine.kt`, `LocalExpenseLlmEngine.ios.kt`)
```kotlin
// shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/domain/ai/LocalExpenseLlmEngine.kt
package com.cybernerd404.fairsplit.domain.ai

import androidx.compose.runtime.Composable
import com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult
import kotlinx.coroutines.flow.StateFlow

sealed interface LocalModelState {
    data object NotDownloaded : LocalModelState
    data class Downloading(val progress: Float) : LocalModelState
    data object Ready : LocalModelState
    data class Error(val message: String) : LocalModelState
    data object NotSupported : LocalModelState
}

interface LocalExpenseLlmEngine {
    val modelState: StateFlow<LocalModelState>
    suspend fun downloadModel()
    suspend fun deleteModel()
    suspend fun parseExpenseOffline(
        rawText: String,
        sourceType: String = "RECEIPT",
        memberNames: List<String> = emptyList()
    ): Result<AiExpenseParseResult>
}

@Composable
expect fun rememberLocalExpenseLlmEngine(): LocalExpenseLlmEngine
```

```kotlin
// shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/domain/ai/AiModule.kt
package com.cybernerd404.fairsplit.domain.ai

import org.koin.core.module.Module

expect val aiModule: Module
```

- **Android** ([`AndroidLocalExpenseLlmEngine.kt`](shared/src/androidMain/kotlin/com/cybernerd404/fairsplit/domain/ai/AndroidLocalExpenseLlmEngine.kt)): Koin `single`, downloads the 547 MB `.task` model on-demand to `filesDir/models/` (atomic `.tmp` rename), guards native MediaPipe `LlmInference` + `LlmInferenceSession` (`temperature = 0.0f`, `topK = 1`) with a `Mutex`, checks `sizeInTokens`, sanitizes JSON via `LlmJsonSanitizer`, and validates parsed amounts against `OfflineReceiptHeuristicParser`.
- **iOS** ([`LocalExpenseLlmEngine.ios.kt`](shared/src/iosMain/kotlin/com/cybernerd404/fairsplit/domain/ai/LocalExpenseLlmEngine.ios.kt)): emits `LocalModelState.NotSupported`.

---

### 3.3 Koin DI Modules & Ktor Client Wiring

Files:
- [`shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/AppModule.kt`](shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/AppModule.kt)
- [`shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/NetworkModule.kt`](shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/NetworkModule.kt)
- [`shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/RepositoryModule.kt`](shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/RepositoryModule.kt)
- [`shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/UseCaseModule.kt`](shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/UseCaseModule.kt)
- [`shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/ViewModelModule.kt`](shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/di/ViewModelModule.kt)

```kotlin
// AppModule.kt
fun appModule() = listOf(
    networkModule,
    notificationModule, // expect val
    googleAuthModule,   // expect val
    aiModule,           // expect val
    repositoryModule,
    useCaseModule,
    viewModelModule
)
```

```kotlin
// NetworkModule.kt
val networkModule = module {
    single<TokenStorage> { SettingsTokenStorage() }

    single {
        HttpClient {
            defaultRequest {
                url(ApiConfig.baseUrl)
            }
            install(ContentNegotiation) {
                json(Json {
                    explicitNulls = false
                    prettyPrint = true
                    isLenient = true
                    ignoreUnknownKeys = true
                })
            }
            install(Logging) {
                logger = object : Logger {
                    override fun log(message: String) {
                        Napier.d(tag = "FAIRSPLIT_HTTP", message = message)
                    }
                }
                level = LogLevel.ALL
            }
            install(HttpTimeout) {
                socketTimeoutMillis = 15_000
                requestTimeoutMillis = 30_000
            }
            install(io.ktor.client.plugins.websocket.WebSockets) {
                pingIntervalMillis = 15_000L
            }
        }
    }

    single<RemoteHealthDataSource> { RemoteHealthDataSourceImpl(get()) }
    single<RemoteAuthDataSource> { RemoteAuthDataSourceImpl(get()) }
    single<RemoteUserDataSource> { RemoteUserDataSourceImpl(get(), get()) }
    single<RemoteSyncDataSource> { RemoteSyncDataSourceImpl(get(), get()) }
    single<RealtimeDataSource> { RealtimeDataSourceImpl(get(), get()) }
}
```

> Auth header injection (`Bearer $token` + `X-User-Id` / `X-User-Name`) is applied per-request inside `RemoteSyncDataSourceImpl.attachAuthAndUser()` reading from `TokenStorage` and `LocalDatabase.getUserProfile()`.

```kotlin
// RepositoryModule.kt
val repositoryModule = module {
    single { OutboxSyncManager(get()) }
    single<OtpProvider> { DevelopmentOtpProvider(devOtpEnabled = true, defaultOtp = "123456") }
    single<AuthRepository> { AuthRepositoryImpl(get(), get(), get(), get()) }
    single<EpicRepository> { EpicRepositoryImpl(get(), get()) }
    single<ExpenseRepository> { ExpenseRepositoryImpl(get(), get()) }
    single<TransactionRepository> { TransactionRepositoryImpl(get()) }
    single<UserRepository> { UserRepositoryImpl(get(), get()) }
    single<ActivityRepository> { ActivityRepositoryImpl(get()) }
}
```

```kotlin
// App.kt (Koin + Voyager root bootstrap)
@Composable
fun App() {
    remember {
        try { Napier.base(DebugAntilog()) } catch (_: Exception) {}
    }

    val isKoinStarted = remember {
        try { KoinPlatformTools.defaultContext().getOrNull() != null } catch (_: Exception) { false }
    }

    if (isKoinStarted) {
        KoinContext { AppContent() }
    } else {
        KoinApplication(application = { modules(appModule()) }) { AppContent() }
    }
}
```

---

### 3.4 Offline-First `SyncStatus` + FIFO `OutboxSyncManager`

Files:
- [`shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/domain/model/SyncStatus.kt`](shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/domain/model/SyncStatus.kt)
- [`shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/data/local/SyncOutboxItem.kt`](shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/data/local/SyncOutboxItem.kt)
- [`shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/data/sync/OutboxSyncManager.kt`](shared/src/commonMain/kotlin/com/cybernerd404/fairsplit/data/sync/OutboxSyncManager.kt)

```kotlin
// SyncStatus.kt
@Serializable
enum class SyncStatus {
    SYNCED,
    PENDING_CREATE,
    PENDING_UPDATE,
    PENDING_DELETE
}

// SyncOutboxItem.kt
@Serializable
enum class OutboxAction {
    CREATE_EPIC,
    UPDATE_EPIC,
    DELETE_EPIC,
    CREATE_EXPENSE,
    UPDATE_EXPENSE,
    DELETE_EXPENSE,
    CREATE_TRANSACTION,
    ADD_ACTIVITY
}

@Serializable
data class SyncOutboxItem(
    val id: String,
    val action: OutboxAction,
    val targetId: String,
    val epicId: String? = null,
    val payloadJson: String,
    val timestamp: Long,
    val retryCount: Int = 0
)
```

Core FIFO outbox execution pattern in `OutboxSyncManager`:
1. **Local Write First**: Repositories write to `MockDataProvider` + `LocalDatabase` with `syncStatus = SyncStatus.PENDING_CREATE`, enqueue a `SyncOutboxItem`, call `outboxSyncManager?.triggerSync()` non-blockingly, and immediately return success.
2. **Mutex + Strict FIFO Loop**:
   ```kotlin
   suspend fun flushOutbox() {
       syncMutex.withLock {
           val comparator = compareBy<SyncOutboxItem> { it.timestamp }
               .thenBy { actionPriority(it.action) }

           while (true) {
               val nextItem = LocalDatabase.getOutboxItems().minWithOrNull(comparator) ?: break
               val success = processItem(nextItem)
               if (success) {
                   LocalDatabase.removeOutboxItem(nextItem.id)
               } else {
                   // Halt immediately on network failure so dependent items wait
                   break
               }
           }
       }
   }
   ```
3. **Server ID Remapping & Self-Healing**: When `CREATE_EPIC` / `CREATE_EXPENSE` gets a server-assigned UUID back, `OutboxSyncManager` updates `MockDataProvider`, `LocalDatabase`, and rewrites all queued `SyncOutboxItem` payloads referencing the old ID before the next `while` iteration reads the queue head.
4. **Non-Destructive Server Refresh**: On `getEpics()` / `getExpensesForEpic()`, pending items (`syncStatus != SyncStatus.SYNCED`) are preserved on top of server items, and network failures are caught cleanly so cached disk state is never wiped.

---

## 4. New Project Bootstrap Checklist (< 30 Minutes)

1. **Initialize Multiplatform Modules & Version Catalog (5 min)**
   - Create `gradle/libs.versions.toml` with Kotlin `2.4.20`, Compose Multiplatform `1.11.1`, Ktor `3.0.3`, Koin `3.5.6`, `multiplatform-settings-no-arg` `1.3.0`, Voyager `1.1.0-beta02`, Napier `2.7.1`.
   - Configure `shared/build.gradle.kts` (`iosArm64`, `iosSimulatorArm64`, `android` KMP library with `withHostTest`, `commonMain`, `androidMain`, `iosMain`, `commonTest`).
   - Add `AppContextHolder.init(this)` in `androidApp/.../MainActivity.kt` and `MainViewController()` in `iosMain`.

2. **Drop in Core Primitives (5 min)**
   - Copy `DataResource.kt`, `safeApiCall.kt`, `UuidUtils.kt`, `DateTimeUtils.kt` (`.android.kt` / `.ios.kt`), and `Platform.kt` (`.android.kt` / `.ios.kt`).
   - Create `LocalDatabase.kt` backed by `Settings()` + `InMemorySettings` fallback + `overrideSettingsForTest(...)`.

3. **Set Up Networking & Koin DI Graph (5 min)**
   - Add `ApiConfig.kt`, `TokenStorage.kt`, `NetworkModule.kt` (Ktor `HttpClient` + `ContentNegotiation` + `Logging` + `HttpTimeout` + `WebSockets`), `RepositoryModule.kt`, `UseCaseModule.kt`, `ViewModelModule.kt`, and `AppModule.kt`.
   - Wire `App()` with `KoinApplication(application = { modules(appModule()) })` + Voyager `Navigator`.

4. **Enable Offline-First Sync Engine (8 min)**
   - Add `SyncStatus.kt`, `SyncOutboxItem.kt`, and `OutboxSyncManager.kt`.
   - Follow the 4-step mutation rule in every `*RepositoryImpl`:
     1. Generate a UUID v4 (`generateUuidV4()`).
     2. Write locally (`PENDING_CREATE` / `PENDING_UPDATE`) and persist to `LocalDatabase`.
     3. Enqueue `SyncOutboxItem`.
     4. Call `outboxSyncManager.triggerSync()` and return `DataResource.success(entity)`.
   - Trigger `outboxSyncManager.triggerSync()` in `SplashScreen` and `flushOutbox()` at the start of `getEpics()` / pull-to-refresh.

5. **Add Platform Capabilities & Host Tests (7 min)**
   - Define `expect`/`actual` UI hooks for any native hardware features (`MediaPicker`, `ReceiptTextExtractor`, `VoiceInputRecognizer`, `ShareLauncher`) and `expect val <feature>Module: Module` for DI-managed native engines (`aiModule`, `googleAuthModule`, `notificationModule`).
   - Add `OfflineFirstOutboxSyncTest` using `InMemorySettings` + `LocalDatabase.overrideSettingsForTest(...)` + `kotlinx.coroutines.test.runTest` and verify via `./gradlew :shared:testAndroidHostTest`.
