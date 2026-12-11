import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/**
 * 正式版签名配置。凭据放 `keystore.properties`（已 gitignore，**必须自行备份**：
 * 丢了就无法给已安装的用户发升级包，签名不一致会直接装不上）。
 * 文件不存在时 release 仍可编译，只是产出未签名包 —— 方便别人拉代码就能跑。
 */
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.xukan.app"
    compileSdk = 36
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "com.xukan.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 20
        versionName = "1.0.19"
    }

    signingConfigs {
        /**
         * 正式签名：
         * - 本地：keystore.properties（不入库，自行备份）
         * - CI：RELEASE_KEYSTORE_PATH 由工作流从仓库 Secret 解出后注入
         */
        val releaseKeystore = System.getenv("RELEASE_KEYSTORE_PATH")
        when {
            keystoreProps.getProperty("storeFile") != null -> create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
            releaseKeystore != null && file(releaseKeystore).exists() -> create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
            }
        }
        /**
         * CI 固定调试签名。
         *
         * 默认的 debug 签名是每台机器各自生成的，GitHub runner 每次都是新机器，
         * 于是「装上—更新」永远报签名不一致，必须先卸载（数据全丢）。
         * 这里从仓库 Secret 解出一份固定的密钥库，路径由 CI_KEYSTORE_PATH 注入；
         * 本地没有这个环境变量时，自动退回默认 debug 签名，不影响本地开发。
         */
        val ciKeystore = System.getenv("CI_KEYSTORE_PATH")
        if (ciKeystore != null && file(ciKeystore).exists()) {
            create("ci") {
                storeFile = file(ciKeystore)
                storePassword = System.getenv("CI_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CI_KEY_ALIAS")
                keyPassword = System.getenv("CI_KEY_PASSWORD") ?: System.getenv("CI_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            // 与正式版彻底分开：包名和名字都带后缀，两个版本可以同时装在手机上，
            // 无障碍设置里也能一眼分清哪个是哪个。
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // CI 上换成固定签名，新包可以直接覆盖旧包
            signingConfigs.findByName("ci")?.let { signingConfig = it }
        }
        release {
            // 生产形态：R8 混淆 + 资源压缩
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.10.1")

    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
