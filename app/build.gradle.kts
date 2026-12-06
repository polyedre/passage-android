import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.kotlin.compose)
}

// Version comes from the git tag in CI (e.g. v1.2.3 -> 1.2.3 / 10203).
val appVersionName: String = providers.gradleProperty("appVersion").getOrElse("0.1.0")
val appVersionCode: Int =
  appVersionName.split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    .let { (it + listOf(0, 0, 0)).take(3) }
    .let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }
    .coerceAtLeast(1)

val keystoreProps =
  Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use(::load)
  }

android {
  namespace = "app.agepass"
  compileSdk = 35

  defaultConfig {
    applicationId = "app.agepass"
    minSdk = 30
    targetSdk = 35
    versionCode = appVersionCode
    versionName = appVersionName
    ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
  }

  signingConfigs {
    if (keystoreProps.isNotEmpty()) {
      create("release") {
        storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
        storePassword = keystoreProps.getProperty("storePassword")
        keyAlias = keystoreProps.getProperty("keyAlias")
        keyPassword = keystoreProps.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.findByName("release")
    }
    debug { applicationIdSuffix = ".debug" }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    isCoreLibraryDesugaringEnabled = true
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }

  // The age binaries are shipped as lib*.so so Android extracts them into the
  // (executable) native library directory.
  packaging {
    jniLibs.useLegacyPackaging = true
    resources.excludes +=
      listOf("META-INF/*.md", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES",
        "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "plugin.properties", "about.html")
  }
  sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("generated/agebin"))
  dependenciesInfo {
    includeInApk = false
    includeInBundle = false
  }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// ---- age binaries (official Go implementation, filippo.io/age) ----------------

val goAbis = mapOf("arm64-v8a" to ("arm64" to ""), "armeabi-v7a" to ("arm" to "7"), "x86_64" to ("amd64" to ""))
val nativeDir = rootProject.layout.projectDirectory.dir("native")
val ageOut = layout.buildDirectory.dir("generated/agebin")

val buildAgeTasks =
  goAbis.flatMap { (abi, goArch) ->
    listOf("age" to "libage.so", "age-keygen" to "libage_keygen.so").map { (cmd, lib) ->
      tasks.register<Exec>("buildGo-${cmd}-${abi}") {
        group = "age"
        inputs.files(nativeDir.file("go.mod"), nativeDir.file("go.sum"))
        val out = ageOut.map { it.file("$abi/$lib") }
        outputs.file(out)
        workingDir = nativeDir.asFile
        environment("CGO_ENABLED", "0")
        environment("GOOS", "linux")
        environment("GOARCH", goArch.first)
        if (goArch.second.isNotEmpty()) environment("GOARM", goArch.second)
        environment("GOFLAGS", "-mod=readonly -p=1")
        environment("GOMAXPROCS", "2")
        commandLine("go", "build", "-trimpath", "-buildvcs=false", "-ldflags=-s -w -buildid=",
          "-o", out.get().asFile.absolutePath, "filippo.io/age/cmd/$cmd")
      }
    }
  }

// Host build used by JVM unit tests (interop with the real age implementation).
val buildHostAge =
  listOf("age", "age-keygen").map { cmd ->
    tasks.register<Exec>("buildGoHost-$cmd") {
      group = "age"
      inputs.files(nativeDir.file("go.mod"), nativeDir.file("go.sum"))
      val out = layout.buildDirectory.file("host-age/$cmd")
      outputs.file(out)
      workingDir = nativeDir.asFile
      environment("CGO_ENABLED", "0")
      environment("GOFLAGS", "-mod=readonly -p=1")
      environment("GOMAXPROCS", "2")
      commandLine("go", "build", "-trimpath", "-o", out.get().asFile.absolutePath, "filippo.io/age/cmd/$cmd")
    }
  }

tasks.named("preBuild") { dependsOn(buildAgeTasks) }

tasks.withType<Test>().configureEach {
  dependsOn(buildHostAge)
  systemProperty("age.bin", layout.buildDirectory.file("host-age/age").get().asFile.absolutePath)
  systemProperty("ageKeygen.bin", layout.buildDirectory.file("host-age/age-keygen").get().asFile.absolutePath)
}

dependencies {
  coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
  implementation(platform(libs.compose.bom))
  implementation(libs.compose.ui)
  implementation(libs.compose.material3)
  implementation(libs.compose.material.icons)
  implementation(libs.compose.ui.tooling.preview)
  debugImplementation(libs.compose.ui.tooling)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.fragment) // biometric drags an old fragment that breaks ActivityResult APIs
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.jgit)
  implementation(libs.sshj)
  implementation(libs.eddsa)
  implementation(libs.bouncycastle.bcprov)
  implementation(libs.bouncycastle.bcpkix)
  implementation(libs.slf4j.nop)
  implementation(libs.zxing.core)
  testImplementation(libs.junit)
}
