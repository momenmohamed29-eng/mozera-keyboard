import java.net.URL
import java.util.zip.GZIPInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.liquidglass.keyboard"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.liquidglass.keyboard"
        minSdk = 26
        targetSdk = 34
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 3
        versionName = "2.1.0-mozera"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // CI installs this persistent development key before Gradle runs.
    // Use it explicitly so debug APK signatures stay identical between builds.
    val stableDebugKeystore = file("${System.getProperty("user.home")}/.android/debug.keystore")
    if (stableDebugKeystore.exists()) {
        signingConfigs.create("stableCiDebug") {
            storeFile = stableDebugKeystore
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildFeatures {
        buildConfig = true
    }
    buildTypes {
        getByName("debug") {
            if (stableDebugKeystore.exists()) {
                signingConfig = signingConfigs.getByName("stableCiDebug")
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

// Download the openly licensed, frequency-ranked Arabic and English word lists
// and package a compact top-50k offline index in the APK.
val mozeraDictionaryAssets = layout.buildDirectory.dir("generated/mozera-dictionary-assets")
android.sourceSets.getByName("main").assets.srcDir(mozeraDictionaryAssets)

val prepareMozeraDictionaries = tasks.register("prepareMozeraDictionaries") {
    outputs.dir(mozeraDictionaryAssets)
    doLast {
        if (providers.gradleProperty("mozeraOfflineDictionaries").orNull == "true") {
            logger.lifecycle("MOZERA dictionary downloads skipped by -PmozeraOfflineDictionaries=true; the IME will use its bundled starter vocabulary.")
            return@doLast
        }
        val outputDir = File(mozeraDictionaryAssets.get().asFile, "dictionary")
        outputDir.mkdirs()
        // Two independent hosting paths per language. The preferred compressed
        // WM Keyboard mirror is fast; the upstream FrequencyWords text file is
        // the failover if the mirror or gzip asset is unavailable.
        val sources = listOf(
            "ar_words.txt" to listOf(
                "https://raw.githubusercontent.com/wasi-master/wmkeyboard-data/master/data/ar/ar_full.txt.gz",
                "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/ar/ar_50k.txt",
                "https://cdn.jsdelivr.net/gh/hermitdave/FrequencyWords@master/content/2018/ar/ar_50k.txt"
            ),
            "en_words.txt" to listOf(
                "https://raw.githubusercontent.com/wasi-master/wmkeyboard-data/master/data/en/en_full.txt.gz",
                "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/en/en_50k.txt",
                "https://cdn.jsdelivr.net/gh/hermitdave/FrequencyWords@master/content/2018/en/en_50k.txt"
            )
        )
        sources.forEach { (outputName, sourceUrls) ->
            val outputFile = File(outputDir, outputName)
            if (!outputFile.exists() || outputFile.length() == 0L) {
                val temporaryFile = File(outputDir, "$outputName.tmp")
                var downloaded = false
                var lastFailure: Exception? = null
                for (sourceUrl in sourceUrls) {
                    if (downloaded) break
                    for (attempt in 1..1) {
                        try {
                            temporaryFile.delete()
                            var wordCount = 0
                            URL(sourceUrl).openConnection().apply {
                                connectTimeout = 10_000
                                readTimeout = 25_000
                            }.getInputStream().use { raw ->
                                val decoded = if (sourceUrl.endsWith(".gz")) GZIPInputStream(raw) else raw
                                decoded.bufferedReader(Charsets.UTF_8).useLines { lines ->
                                    temporaryFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                                        lines.take(50_000).forEach { line ->
                                            val word = line.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                                            if (word.isNotEmpty() && word.any { it.isLetter() }) {
                                                writer.append(word)
                                                writer.newLine()
                                                wordCount += 1
                                            }
                                        }
                                    }
                                }
                            }
                            downloaded = wordCount >= 1_000 && temporaryFile.exists() && temporaryFile.length() > 0L
                            if (downloaded) {
                                logger.lifecycle("MOZERA dictionary $outputName: packaged $wordCount words from $sourceUrl")
                                break
                            } else {
                                lastFailure = IllegalStateException("Source contained only $wordCount usable words")
                                temporaryFile.delete()
                            }
                        } catch (failure: Exception) {
                            lastFailure = failure
                            temporaryFile.delete()
                        }
                    }
                }
                if (!downloaded) {
                    logger.warn("MOZERA dictionary $outputName could not be downloaded (${lastFailure?.message ?: "empty download"}). The app will use its built-in starter vocabulary instead.")
                    return@forEach
                }
                if (!temporaryFile.renameTo(outputFile)) {
                    temporaryFile.copyTo(outputFile, overwrite = true)
                    temporaryFile.delete()
                }
            }
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(prepareMozeraDictionaries)
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.5.2")
    androidTestImplementation("androidx.test:core:1.5.0")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
}
