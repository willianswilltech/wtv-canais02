import java.security.MessageDigest

plugins {
  alias(libs.plugins.android.application)
}

android {
  namespace = "com.wtv.canais"
  compileSdk = 36

  val wtvVersionCode = (project.findProperty("WTV_VERSION_CODE") as? String)?.toIntOrNull() ?: 126
  val wtvVersionName = (project.findProperty("WTV_VERSION_NAME") as? String)?.trim().takeUnless { it.isNullOrEmpty() } ?: "2.4.16"
  val wtvUpdateUrl = ((project.findProperty("WTV_UPDATE_URL") as? String) ?: "").trim()
  val wtvMacApiUrl = ((project.findProperty("WTV_MAC_API_URL") as? String) ?: "").trim()
  val escapedUpdateUrl = wtvUpdateUrl.replace("\\", "\\\\").replace("\"", "\\\"")
  val escapedMacApiUrl = wtvMacApiUrl.replace("\\", "\\\\").replace("\"", "\\\"")

  defaultConfig {
    applicationId = "com.wtv.canais"
    minSdk = 24
    targetSdk = 36
    versionCode = wtvVersionCode
    versionName = wtvVersionName
    buildConfigField("String", "DEFAULT_UPDATE_URL", "\"$escapedUpdateUrl\"")
    buildConfigField("String", "DEFAULT_MAC_API_URL", "\"$escapedMacApiUrl\"")
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    buildConfig = true
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.recyclerview)
  implementation(libs.androidx.activity.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.webkit)

  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.exoplayer.hls)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.datasource.okhttp)

  implementation(libs.okhttp)
  implementation(libs.glide)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.zxing.core)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation("org.json:json:20240303")
}

tasks.register("publishUpdate") {
  group = "distribution"
  description = "Gera o APK e o manifesto version.json em dist/update/ para atualização automática OTA."
  dependsOn("assembleDebug")

  val vCode = (project.findProperty("WTV_VERSION_CODE") as? String)?.toIntOrNull() ?: 128
  val vName = (project.findProperty("WTV_VERSION_NAME") as? String)?.trim().takeUnless { it.isNullOrEmpty() } ?: "2.4.18"
  val rawUpdateUrl = ((project.findProperty("WTV_UPDATE_URL") as? String) ?: "").trim()
  val customBase = ((project.findProperty("WTV_BASE_URL") as? String) ?: "").trim()
  val notesText = ((project.findProperty("WTV_UPDATE_NOTES") as? String) ?: "Atualização do aplicativo WTV Canais com melhorias e correções.").trim()
  val isMandatory = ((project.findProperty("WTV_MANDATORY") as? String) ?: "false").toBoolean()
  val srcApk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
  val outDir = rootProject.layout.projectDirectory.dir("dist/update")

  doLast {
    val apk = srcApk.get().asFile
    require(apk.exists()) { "APK não encontrado em ${apk.absolutePath}" }
    val destDir = outDir.asFile.apply { mkdirs() }
    val apkFileName = "WTV-CANAIS-v$vName.apk"
    val destApk = destDir.resolve(apkFileName)
    apk.copyTo(destApk, overwrite = true)

    val digest = MessageDigest.getInstance("SHA-256")
    destApk.inputStream().use { input ->
      val buf = ByteArray(8192)
      while (true) {
        val read = input.read(buf)
        if (read <= 0) break
        digest.update(buf, 0, read)
      }
    }
    val sha256 = digest.digest().joinToString("") { "%02x".format(it) }

    val basePrefix = when {
      customBase.isNotEmpty() -> customBase.trimEnd('/')
      rawUpdateUrl.startsWith("https://api.github.com/repos/") -> {
        val afterRepos = rawUpdateUrl.removePrefix("https://api.github.com/repos/")
        val ownerRepo = afterRepos.substringBefore("/contents/")
        "https://raw.githubusercontent.com/$ownerRepo/main/dist/update"
      }
      rawUpdateUrl.contains("/") -> rawUpdateUrl.substringBeforeLast('/')
      else -> ""
    }
    val apkUrl = if (basePrefix.isNotEmpty()) "$basePrefix/$apkFileName" else apkFileName
    val escapedNotes = notesText.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
    val json = """
      |{
      |  "versionCode": $vCode,
      |  "versionName": "$vName",
      |  "apkUrl": "$apkUrl",
      |  "notes": "$escapedNotes",
      |  "mandatory": $isMandatory,
      |  "sha256": "$sha256"
      |}
    """.trimMargin() + "\n"

    destDir.resolve("version.json").writeText(json, Charsets.UTF_8)
    println("Pacote OTA gerado em: ${destDir.absolutePath}")
    println(" - APK: ${destApk.absolutePath}")
    println(" - Manifesto: ${destDir.resolve("version.json").absolutePath}")
  }
}
