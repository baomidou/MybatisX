import org.jetbrains.intellij.platform.gradle.TestFrameworkType

plugins {
    id("org.jetbrains.intellij.platform") version "2.18.1"
    kotlin("jvm") version "2.4.20"
}
intellijPlatform{
    pluginConfiguration  {
        ideaVersion {
            sinceBuild = "251"
            untilBuild = "263.*"
        }
    }
}

repositories {
    mavenLocal()
    maven { url=uri("https://maven.aliyun.com/repository/public/") }
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
        jetbrainsRuntime()
    }
    maven { url=uri("https://plugins.gradle.org/m2/") }
    maven { url=uri("https://oss.sonatype.org/content/repositories/releases/") }
    maven { url=uri("https://dl.bintray.com/jetbrains/intellij-plugin-service") }
    maven { url=uri("https://dl.bintray.com/jetbrains/intellij-third-party-dependencies/") }
    maven("https://maven.aliyun.com/repository/gradle-plugin")
    maven {url=uri("https://oss.sonatype.org/content/repositories/snapshots/")}
}


// 各种版本去这里找
// https://www.jetbrains.com/intellij-repository/releases
group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

// =========================================================================
// Freemarker Shade
// 把 freemarker-2.3.35.jar 拆出插件不用的 freemarker.ext / tools /
// cache.soft / log 子包，替换为单 shaded jar 供 bundled 进 plugin lib。
// 用户模板的 #list/#if 等 freemarker 能力永不剥离。
// =========================================================================
val freemarkerShadeConfiguration = configurations.detachedConfiguration()

fun freemarkerShadeConfiguration(dependency: String) {
    freemarkerShadeConfiguration.dependencies.add(dependencies.create(dependency))
}

tasks.register<Jar>("shadedFreemarker") {
    val fmFiles = freemarkerShadeConfiguration.resolve()
    from(zipTree(fmFiles.first())) {
        exclude("freemarker/ext/**")
        exclude("freemarker/tools/**")
        exclude("freemarker/cache/soft/**")
        exclude("freemarker/log/**")
    }
    archiveFileName.set("freemarker-shaded.jar")
    destinationDirectory.set(layout.buildDirectory.dir("shaded"))
    outputs.cacheIf { true }
}

val shadedFreemarkerProvider = tasks.named<Jar>("shadedFreemarker").flatMap { it.archiveFile }

dependencies {
    implementation("com.softwareloop:mybatis-generator-lombok-plugin:1.0")
    implementation("io.github.kostaskougios:cloning:1.13.0")
    implementation("org.mybatis.generator:mybatis-generator-core:1.4.0")
    implementation(files(shadedFreemarkerProvider))
    implementation("com.itranswarp:compiler:1.0")

    freemarkerShadeConfiguration("org.freemarker:freemarker:2.3.35")

    testImplementation("junit:junit:4.13.1")
    testImplementation("commons-io:commons-io:2.22.0")
    compileOnly("org.projectlombok:lombok:1.18.48")
    annotationProcessor ("org.projectlombok:lombok:1.18.48")

    intellijPlatform {
        intellijIdeaUltimate("2025.1")
        bundledModule("org.intellij.intelliLang")
        bundledPlugins(providers.gradleProperty("platformBundledPlugins").map { it.split(',') })
        plugins(providers.gradleProperty("platformPlugins").map { it.split(',') })

        pluginVerifier()
        zipSigner()
        testFramework(TestFrameworkType.Platform)
        testFramework(TestFrameworkType.Plugin.Java)
    }
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
}

tasks.named("buildSearchableOptions").configure {
    enabled = false
}

// =========================================================================
// SQL & MyBatis Formatter Local Gradle Orchestration Tasks
// =========================================================================
fun buildFormatterCliArgs(mode: String): List<String> {
    val cliArgs = mutableListOf("--mode=$mode")
    val targetProp = providers.gradleProperty("formatTarget").orNull
        ?: "sample/mybatis3-demo/src/main/resources/mapper"
    cliArgs.add("--target=$targetProp")
    providers.gradleProperty("formatConfig").orNull?.takeIf { it.isNotBlank() }?.let {
        cliArgs.add("--config=$it")
    }
    providers.gradleProperty("formatDialect").orNull?.takeIf { it.isNotBlank() }?.let {
        cliArgs.add("--dialect=$it")
    }
    providers.gradleProperty("formatPreset").orNull?.takeIf { it.isNotBlank() }?.let {
        cliArgs.add("--preset=$it")
    }
    return cliArgs
}

tasks.register<JavaExec>("formatSql") {
    group = "formatting"
    description = "Format SQL and MyBatis Mapper XML files via SqlFormatterCli."
    dependsOn("compileJava")
    classpath = sourceSets.main.get().output
    mainClass.set("com.baomidou.plugin.idea.mybatisx.format.cli.SqlFormatterCli")
    args(buildFormatterCliArgs("format"))
}

tasks.register<JavaExec>("checkSqlFormat") {
    group = "verification"
    description = "Verify SQL and MyBatis Mapper XML formatting and idempotency without modifying files."
    dependsOn("compileJava")
    classpath = sourceSets.main.get().output
    mainClass.set("com.baomidou.plugin.idea.mybatisx.format.cli.SqlFormatterCli")
    args(buildFormatterCliArgs("check"))
}

tasks.register<Test>("formatSqlTest") {
    group = "verification"
    description = "Run unit and integration tests for the SQL & MyBatis formatter engine."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter {
        includeTestsMatching("com.baomidou.plugin.idea.mybatisx.format.*")
    }
}
