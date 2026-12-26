import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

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

dependencies {
    implementation("com.softwareloop:mybatis-generator-lombok-plugin:1.0")
    implementation("org.mybatis.generator:mybatis-generator-core:1.4.0")
    implementation("org.freemarker:freemarker:2.3.35")
    implementation("com.itranswarp:compiler:1.0")
    implementation("com.alibaba:druid:1.2.28")
    implementation("com.github.mwiede:jsch:2.27.3")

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
    options.debugOptions.debugLevel = "lines,source"
}

tasks.named("buildSearchableOptions").configure {
    enabled = false
}

val freemarkerExcludedPrefixes = listOf(
    "freemarker/ext/jakarta/",
    "freemarker/ext/jsp/",
    "freemarker/ext/servlet/",
    "freemarker/ext/xml/",
    "freemarker/ext/jdom/",
    "freemarker/ext/jython/",
    "freemarker/ext/ant/",
    "freemarker/ext/rhino/",
    "META-INF/native-image/",
    "META-INF/maven/"
)

val mbgExcludedPrefixes = listOf(
    "org/mybatis/generator/runtime/kotlin/",
    "org/mybatis/generator/ant/",
    "META-INF/maven/"
)

val druidExcludedPrefixes = listOf(
    "com/alibaba/druid/pool/",
    "com/alibaba/druid/filter/",
    "com/alibaba/druid/proxy/",
    "com/alibaba/druid/stat/",
    "com/alibaba/druid/support/",
    "com/alibaba/druid/mock/",
    "com/alibaba/druid/wall/",
    "support/",
    "META-INF/druid/wall/",
    "tpch/",
    "META-INF/maven/"
)

// Retained because Druid's StringUtils, SQLUtils, and SQLSelectListCache call LogFactory in <clinit>.
val druidIncludedPrefixes = listOf(
    "com/alibaba/druid/support/logging/"
)

fun excludedPrefixesForNestedJar(entryName: String): List<String> {
    val fileName = entryName.substringAfterLast('/')
    return when {
        fileName.startsWith("freemarker-") -> freemarkerExcludedPrefixes
        fileName.startsWith("mybatis-generator-core-") -> mbgExcludedPrefixes
        fileName.startsWith("druid-") -> druidExcludedPrefixes
        fileName.startsWith("jsch-") -> listOf("META-INF/maven/")
        else -> emptyList()
    }
}

fun includedPrefixesForNestedJar(entryName: String): List<String> {
    val fileName = entryName.substringAfterLast('/')
    return when {
        fileName.startsWith("druid-") -> druidIncludedPrefixes
        else -> emptyList()
    }
}

fun recompressZipStream(
    input: java.io.InputStream,
    output: java.io.OutputStream,
    recompressNestedJars: Boolean,
    excludedPrefixes: List<String> = emptyList(),
    includedPrefixes: List<String> = emptyList()
) {
    val tmpZip = File.createTempFile("mybatisx-recomp-", ".zip")
    try {
        tmpZip.outputStream().use { input.copyTo(it) }
        ZipFile(tmpZip).use { zipFile ->
            ZipOutputStream(output).use { zos ->
                zos.setLevel(Deflater.BEST_COMPRESSION)
                val entries = zipFile.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (excludedPrefixes.any { entry.name.startsWith(it) } &&
                        includedPrefixes.none { entry.name.startsWith(it) }) {
                        continue
                    }
                    val newEntry = ZipEntry(entry.name)
                    if (entry.lastModifiedTime != null) {
                        newEntry.lastModifiedTime = entry.lastModifiedTime
                    }
                    if (entry.isDirectory) {
                        zos.putNextEntry(newEntry)
                        zos.closeEntry()
                        continue
                    }
                    zos.putNextEntry(newEntry)
                    zipFile.getInputStream(entry).use { entryStream ->
                        if (recompressNestedJars && entry.name.endsWith(".jar", ignoreCase = true)) {
                            val jarBytes = ByteArrayOutputStream()
                            recompressZipStream(
                                entryStream,
                                jarBytes,
                                recompressNestedJars = false,
                                excludedPrefixes = excludedPrefixesForNestedJar(entry.name),
                                includedPrefixes = includedPrefixesForNestedJar(entry.name)
                            )
                            zos.write(jarBytes.toByteArray())
                        } else {
                            entryStream.copyTo(zos)
                        }
                    }
                    zos.closeEntry()
                }
            }
        }
    } finally {
        tmpZip.delete()
    }
}

fun recompressPluginArchive(zipFile: File) {
    val tmpOut = File(zipFile.parentFile, "${zipFile.name}.tmp")
    zipFile.inputStream().buffered().use { input ->
        tmpOut.outputStream().buffered().use { output ->
            recompressZipStream(input, output, recompressNestedJars = true)
        }
    }
    if (!tmpOut.renameTo(zipFile)) {
        tmpOut.copyTo(zipFile, overwrite = true)
        tmpOut.delete()
    }
}

tasks.named("buildPlugin").configure {
    doLast {
        outputs.files.files
            .filter { it.isFile && it.extension.equals("zip", ignoreCase = true) }
            .forEach { archive ->
                val before = archive.length()
                recompressPluginArchive(archive)
                val after = archive.length()
                logger.lifecycle("Recompressed ${archive.name}: $before -> $after bytes")
            }
    }
}

// =========================================================================
// Install built plugin into a local JetBrains IDE (and optional restart)
// =========================================================================

fun resolveIdePluginsDirectory(): File {
    System.getProperty("idea.plugins.path")?.takeIf { it.isNotBlank() }?.let {
        return File(it)
    }
    providers.gradleProperty("installIdePluginsDir").orNull?.takeIf { it.isNotBlank() }?.let {
        return File(it)
    }
    System.getProperty("idea.config.path")?.takeIf { it.isNotBlank() }?.let { configPath ->
        val plugins = File(configPath, "plugins")
        plugins.mkdirs()
        return plugins
    }
    val appData = System.getenv("APPDATA") ?: System.getenv("LOCALAPPDATA")
    if (appData.isNullOrBlank()) {
        error(
            "Cannot resolve IDE plugins directory. " +
                "Run this task from the IDE Gradle tool window, or set installIdePluginsDir in gradle.properties."
        )
    }
    val jetbrains = File(appData, "JetBrains")
    val productDirs = jetbrains.listFiles { file ->
        file.isDirectory && file.name.matches(Regex("""(IntelliJIdea|IdeaIC|PyCharm|WebStorm|GoLand|RubyMine|CLion|Rider|DataGrip).*"""))
    }?.sortedByDescending { it.name }.orEmpty()
    for (product in productDirs) {
        val plugins = File(product, "plugins")
        if (product.isDirectory) {
            plugins.mkdirs()
            return plugins
        }
    }
    error(
        "Cannot resolve IDE plugins directory under $jetbrains. " +
            "Set installIdePluginsDir in gradle.properties to your IDE's plugins folder."
    )
}

fun resolveIdeLauncher(): File? {
    System.getProperty("idea.launcher.path")?.takeIf { it.isNotBlank() }?.let {
        val launcher = File(it)
        if (launcher.isFile) {
            return launcher
        }
    }
    System.getProperty("idea.home.path")?.takeIf { it.isNotBlank() }?.let { homePath ->
        val bin = File(homePath, "bin")
        for (name in listOf("idea64.exe", "idea.exe", "studio64.exe", "webstorm64.exe")) {
            val launcher = File(bin, name)
            if (launcher.isFile) {
                return launcher
            }
        }
    }
    providers.gradleProperty("installIdeLauncher").orNull?.takeIf { it.isNotBlank() }?.let {
        val launcher = File(it)
        if (launcher.isFile) {
            return launcher
        }
    }
    return null
}

tasks.register("installPluginToIde") {
    group = "intellij"
    description = "Builds the plugin ZIP and installs it into the local JetBrains IDE plugins directory."
    dependsOn("buildPlugin")
    doLast {
        val pluginsDir = resolveIdePluginsDirectory()
        val distributions = layout.buildDirectory.dir("distributions").get().asFile
        val zip = distributions.listFiles { file -> file.isFile && file.extension.equals("zip", ignoreCase = true) }
            ?.maxByOrNull { it.lastModified() }
            ?: error("No plugin ZIP found in ${distributions.absolutePath}. Run buildPlugin first.")
        val pluginDirName = providers.gradleProperty("pluginName").get()
        val targetDir = File(pluginsDir, pluginDirName)
        if (targetDir.exists()) {
            targetDir.deleteRecursively()
        }
        pluginsDir.mkdirs()
        copy {
            from(zipTree(zip))
            into(pluginsDir)
        }
        logger.lifecycle("Installed ${zip.name} to ${targetDir.absolutePath}")
        logger.lifecycle("Plugins directory: ${pluginsDir.absolutePath}")
    }
}

tasks.register("restartIde") {
    group = "intellij"
    description = "Restarts the JetBrains IDE install that matches installIdeLauncher / idea.home.path."
    doLast {
        val launcher = resolveIdeLauncher()
        if (launcher == null) {
            logger.warn(
                "IDE launcher not found (idea.launcher.path / idea.home.path / installIdeLauncher). " +
                    "Restart the IDE manually to load the installed plugin."
            )
            return@doLast
        }
        val launcherPath = launcher.absolutePath
        val launcherEsc = launcherPath.replace("'", "''")
        val os = System.getProperty("os.name").orEmpty().lowercase()
        if (os.contains("win")) {
            // idea64.exe restart is unreliable on many Windows setups (including custom javaagents);
            // stop the matching process and start a fresh IDE instance instead.
            val script = layout.buildDirectory.file("tmp/restart-ide.ps1").get().asFile
            script.parentFile.mkdirs()
            script.writeText(
                """
                Start-Sleep -Seconds 2
                ${'$'}target = '$launcherEsc'
                Get-CimInstance Win32_Process -Filter "Name='idea64.exe'" |
                  Where-Object { ${'$'}_.ExecutablePath -ieq ${'$'}target } |
                  ForEach-Object {
                    Stop-Process -Id ${'$'}_.ProcessId -Force -ErrorAction SilentlyContinue
                  }
                Start-Sleep -Seconds 2
                if (-not (Get-Process -Name idea64 -ErrorAction SilentlyContinue | Where-Object { ${'$'}_.Path -ieq ${'$'}target })) {
                  Start-Process -FilePath ${'$'}target
                }
                """.trimIndent()
            )
            ProcessBuilder(
                "powershell",
                "-NoProfile",
                "-ExecutionPolicy",
                "Bypass",
                "-File",
                script.absolutePath
            )
                .directory(rootDir)
                .start()
            logger.lifecycle("Scheduled forced IDE restart for $launcherPath (stop matching idea64.exe, then start again)")
        } else {
            ProcessBuilder(launcher.absolutePath, "restart")
                .directory(rootDir)
                .start()
            logger.lifecycle("Scheduled IDE restart via $launcherPath")
        }
    }
}

tasks.register("installPluginAndRestartIde") {
    group = "intellij"
    description = "Build, install the plugin into the local IDE, then schedule an IDE restart."
    dependsOn("installPluginToIde")
    finalizedBy("restartIde")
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
