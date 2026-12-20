import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.5.0"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

val localIdeaPath: String? = providers.gradleProperty("localIdeaPath").orNull
    ?: listOf(
        "D:\\IntelliJ IDEA 2026.3",
        "C:\\Program Files\\JetBrains\\IntelliJ IDEA 2026.3"
    ).firstOrNull { file(it).exists() }

dependencies {
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")

    intellijPlatform {
        if (localIdeaPath != null && providers.gradleProperty("useRemoteIde").orNull != "true") {
            local(localIdeaPath)
            if (file("$localIdeaPath\\plugins\\jcef-plugin").exists()) {
                bundledPlugin("com.intellij.modules.jcef")
            }
        } else {
            intellijIdeaCommunity("2023.2.6")
        }
        bundledPlugin("com.intellij.java")
        testFramework(TestFrameworkType.Platform)
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

tasks {
    withType<JavaCompile> {
        sourceCompatibility = "11"
        targetCompatibility = "11"
        options.release.set(11)
        options.encoding = "UTF-8"
    }

    withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    buildSearchableOptions {
        enabled = false
    }

    prepareJarSearchableOptions {
        enabled = false
    }

    patchPluginXml {
        sinceBuild.set(providers.gradleProperty("pluginSinceBuild"))
        untilBuild.set(provider { null })
    }
}

intellijPlatform {
    buildSearchableOptions = false
    pluginConfiguration {
        id = "com.finance.cpes.companion"
        name = "CPES Companion"
        version = providers.gradleProperty("pluginVersion")
        description = """
            <p>CPES 票据业务仿真模拟器 IntelliJ IDEA 联调插件（兼容 IDEA 2022.1 ~ 2026.x，业务项目可继续使用 JDK 1.8）。</p>
            <ul>
              <li>CPES 码值、报文号与 XML/JAXB/DTO 驼峰标签宽容行内中文翻译、悬停速查与补全</li>
              <li>代码行号旁 ⚡ 小闪电：一键查官方 XSD 样例与核心字段、向当前渠道推合规模拟下行</li>
              <li>无状态实时 XSD 预检与 191 字节报头体检（零落库污染）</li>
              <li>Console 日志票号/MsgId/错误码超链接、Debug 变量/业务对象右键透视、双击 Shift 全局直查</li>
              <li>一键渠道接入体检（三级门禁 + 回调 probe）、共享环境变更防背刺广播、项目 .cpes-sim.json 零配置</li>
            </ul>
        """.trimIndent()
        vendor {
            name = "CPES Bill Simulator Team"
        }
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = provider { null }
        }
    }
}
