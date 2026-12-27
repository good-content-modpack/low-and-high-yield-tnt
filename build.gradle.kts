import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.jar.JarFile

plugins {
    id("net.minecraftforge.gradle") version "6.0.54"
    id("org.spongepowered.mixin") version "0.7.38"
}

val minecraftVersion = property("minecraft_version") as String
val forgeVersion = property("forge_version") as String
val modId = property("mod_id") as String
val modName = property("mod_name") as String
val modVersion = property("mod_version") as String

version = modVersion
group = property("mod_group") as String
base { archivesName.set(property("artifact_name") as String) }

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(17))
    withSourcesJar()
}

minecraft {
    mappings("official", minecraftVersion)
    runs {
        configureEach {
            workingDirectory(project.file("run"))
            property("forge.logging.console.level", "info")
            mods { create(modId) { source(sourceSets.main.get()) } }
        }
        create("client")
        create("server") { arg("--nogui") }
        create("gameTestServer") {
            workingDirectory(project.file("run-gametest"))
            property("forge.enableGameTest", "true")
            property("forge.gameTestServer", "true")
            property("forge.enabledGameTestNamespaces", modId)
            arg("--nogui")
        }
    }
}

repositories {
    mavenCentral()
    maven("https://maven.minecraftforge.net")
    maven("https://repo.spongepowered.org/repository/maven-public/")
}

dependencies {
    minecraft("net.minecraftforge:forge:$minecraftVersion-$forgeVersion")
    annotationProcessor("org.spongepowered:mixin:0.8.5:processor")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testImplementation("com.fasterxml.jackson.core:jackson-databind:2.18.2")
}

mixin {
    add(sourceSets.main.get(), "yield_tnt.refmap.json")
    config("yield_tnt.mixins.json")
}

tasks.named<Jar>("jar") {
    destinationDirectory = layout.buildDirectory.dir("intermediates/jar")
    finalizedBy("reobfJar")
}
val stageRuntimeJar by tasks.registering {
    dependsOn(tasks.named("reobfJar"))
    val source = layout.buildDirectory.file("reobfJar/output.jar")
    val output = layout.buildDirectory.file("libs/${base.archivesName.get()}-$version.jar")
    inputs.file(source)
    outputs.file(output)
    doLast {
        val target = output.get().asFile.toPath()
        Files.createDirectories(target.parent)
        val temporary = Files.createTempFile(target.parent, ".stage-runtime-", ".jar")
        try {
            Files.copy(source.get().asFile.toPath(), temporary, REPLACE_EXISTING)
            Files.move(temporary, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}
tasks.named("assemble") { dependsOn(stageRuntimeJar) }
val verifyStagedRuntimeJar by tasks.registering {
    group = "verification"
    dependsOn(stageRuntimeJar)
    val archive = layout.buildDirectory.file("libs/${base.archivesName.get()}-$version.jar")
    inputs.file(archive)
    doLast {
        JarFile(archive.get().asFile).use { jar ->
            val configs = jar.manifest?.mainAttributes?.getValue("MixinConfigs").orEmpty().split(',').map(String::trim)
            if ("yield_tnt.mixins.json" !in configs) throw GradleException("Staged runtime has no TNT mixin manifest entry")
            fun requireEntry(name: String) = jar.getJarEntry(name)?.takeIf { !it.isDirectory && it.size > 0 }
                ?: throw GradleException("Staged runtime has no required member: $name")
            requireEntry("com/goodcontent/yieldtnt/mixin/PrimedTntExplosionMixin.class")
            val config = jar.getInputStream(requireEntry("yield_tnt.mixins.json")).bufferedReader().use { it.readText() }
            val refmap = jar.getInputStream(requireEntry("yield_tnt.refmap.json")).bufferedReader().use { it.readText() }
            if (!config.contains("\"PrimedTntExplosionMixin\"") || !config.contains("\"yield_tnt.refmap.json\"")
                || !refmap.contains("PrimedTntExplosionMixin")) {
                throw GradleException("Staged runtime mixin configuration and refmap do not identify native detonation")
            }
        }
    }
}
val requireGameTestTemplate by tasks.registering {
    val template = layout.projectDirectory.file("src/main/resources/gameteststructures/empty.snbt")
    inputs.file(template)
    doLast {
        if (!template.asFile.isFile) throw GradleException("Missing authored GameTest template: ${template.asFile}")
    }
}
val syncGameTestStructures by tasks.registering(Sync::class) {
    dependsOn(requireGameTestTemplate)
    from("src/main/resources/gameteststructures")
    // This subdirectory is reserved for source-owned generated templates only.
    into("run-gametest/gameteststructures")
}
tasks.matching { it.name.startsWith("prepareRunGameTestServer") }.configureEach {
    dependsOn(syncGameTestStructures)
}
var gameTestStartedAt = 0L
tasks.matching { it.name == "runGameTestServer" }.configureEach {
    doFirst { gameTestStartedAt = System.currentTimeMillis() }
    doLast {
        val log = layout.projectDirectory.file("run-gametest/logs/latest.log").asFile
        if (!log.isFile || log.lastModified() < gameTestStartedAt) {
            throw GradleException("GameTest server returned without a fresh execution log")
        }
        val report = log.readText()
        val started = Regex("([1-9][0-9]*) tests are now running!").findAll(report).map { it.groupValues[1] }.toList()
        val finished = Regex("([1-9][0-9]*) GAME TESTS COMPLETE").findAll(report).map { it.groupValues[1] }.toList()
        val witness = "YIELD_TNT_NATIVE authored_variants_prime_with_distinct_power_and_vanilla_remains_untagged detonation=PASS"
        if (started.size != 1 || started != finished
            || !Regex("All [1-9][0-9]* required tests passed \\Q:)\\E").containsMatchIn(report)
            || report.lineSequence().count { it.endsWith(witness) } != 1) {
            throw GradleException("Low- and High-Yield TNT GameTest did not pass with its authored detonation witness")
        }
    }
}
tasks.register("verifyFast") {
    group = "verification"
    dependsOn(tasks.named("check"))
}
tasks.register("verifyFull") {
    group = "verification"
    dependsOn(tasks.named("verifyFast"), tasks.named("runGameTestServer"), verifyStagedRuntimeJar)
}

tasks.processResources {
    val props = mapOf(
        "minecraftVersion" to minecraftVersion,
        "forgeVersion" to forgeVersion,
        "modId" to modId,
        "modName" to modName,
        "modVersion" to modVersion,
    )
    inputs.properties(props)
    filesMatching("META-INF/mods.toml") { expand(props) }
}

tasks.withType<JavaCompile>().configureEach { options.release.set(17) }
tasks.withType<Test>().configureEach { useJUnitPlatform() }

apply(from = "gradle/native-gametest-fixture.gradle")
