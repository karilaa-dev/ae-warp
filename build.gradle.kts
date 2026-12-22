plugins {
    java
}

group = "dev.karilaa"

repositories {
    exclusiveContent {
        forRepository { maven("https://repo.papermc.io/repository/maven-public/") }
        filter {
            includeGroup("io.papermc.paper")
            includeGroup("com.mojang")
            includeGroup("net.md-5")
        }
    }
    exclusiveContent {
        forRepository { maven("https://repo.bluecolored.de/releases/") }
        filter { includeGroup("de.bluecolored") }
    }
    // Shared GitHub runners can hit Maven Central's IP-based rate limit on cold builds.
    if (providers.environmentVariable("GITHUB_ACTIONS").orNull == "true") {
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
}

val paperVersion = providers.gradleProperty("paperVersion").getOrElse("26.3.build.277-stable")
val mockBukkit = when (paperVersion.substringBefore(".build.")) {
    "26.1.2" -> "mockbukkit-v26.1.2:4.115.0"
    "26.2" -> "mockbukkit-v26.2:4.117.0"
    else -> "mockbukkit-v26.3:4.134.1"
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    compileOnly("de.bluecolored:bluemap-api:2.8.4")

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.mockbukkit.mockbukkit:$mockBukkit")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // Paper provides this driver in production.
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.49.1.0")
}

configurations.testImplementation {
    extendsFrom(configurations.compileOnly.get())
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:deprecation")
}

tasks.processResources {
    val pluginVersion = project.version.toString()
    inputs.property("version", pluginVersion)
    filesMatching("paper-plugin.yml") {
        expand("version" to pluginVersion)
    }
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    testLogging { events("failed", "skipped") }
}
