import net.ltgt.gradle.errorprone.errorprone

group = "net.guizhanss"
val mainPackage = "net.guizhanss.minecraft.guizhanlib"

plugins {
    java
    `java-library`
    `maven-publish`
    signing
    id("io.freefair.lombok") version "9.8.3"
    id("net.ltgt.errorprone") version "5.2.0"
    id("com.diffplug.spotless") version "8.11.0"
    id("io.github.gradle-nexus.publish-plugin") version "2.0.0"
    id("com.gradleup.shadow") version "9.6.1"
    id("de.eldoria.plugin-yml.bukkit") version "0.9.0"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

repositories {
    mavenCentral()
    maven("https://jitpack.io/")
    maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/")
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://central.sonatype.com/repository/maven-snapshots/")
}

dependencies {
    fun compileOnlyAndTestImplementation(dependencyNotation: Any) {
        compileOnly(dependencyNotation)
        testImplementation(dependencyNotation)
    }

    implementation("net.guizhanss:guizhanlib-all:3.2.0-SNAPSHOT")
    implementation("org.bstats:bstats-bukkit:3.2.1")
    implementation("com.google.code.findbugs:jsr305:3.0.2")
    api("com.github.houbb:pinyin:0.4.0")

    errorprone("com.google.errorprone:error_prone_core:2.50.0")
    errorprone("com.uber.nullaway:nullaway:0.13.6")

    compileOnlyAndTestImplementation("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnlyAndTestImplementation("com.github.Slimefun:Slimefun4:RC-37")

    // mockbukkit
    testImplementation("org.mockbukkit.mockbukkit:mockbukkit-v1.21:4.116.3")
    // junit
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter-api")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine")
}

java {
    disableAutoTargetJvm()
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
    withJavadocJar()
    withSourcesJar()
}

tasks.compileJava {
    options.encoding = "UTF-8"
}

// NullAway: unannotated types in annotated packages are treated as @NonNull, so a missing
// @Nullable that actually matters fails the build like spotlessCheck does for formatting
tasks.withType<JavaCompile>().configureEach {
    options.errorprone {
        check("NullAway", net.ltgt.gradle.errorprone.CheckSeverity.ERROR)
        option("NullAway:AnnotatedPackages", mainPackage)
    }
    if (name.contains("Test")) {
        options.errorprone { disable("NullAway") }
    }
}

tasks.javadoc {
    options.encoding = "UTF-8"
}

tasks.test {
    useJUnitPlatform()
}

tasks.shadowJar {
    fun doRelocate(from: String, to: String? = null) {
        val last = to ?: from.split(".").last()
        relocate(from, "$mainPackage.libs.$last")
    }

    doRelocate("io.papermc.lib", "paperlib")
    doRelocate("com.github.houbb")
    doRelocate("org.bstats")
    archiveClassifier = ""
}

tasks.build {
    dependsOn(tasks.shadowJar)
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["shadow"])

            artifact(tasks.named("javadocJar").get())
            artifact(tasks.named("sourcesJar").get())

            groupId = rootProject.group as String
            artifactId = project.name
            version = rootProject.version as String

            pom {
                name.set("GuizhanLibPlugin")
                description.set("A library plugin for Slimefun addon development.")
                url.set("https://github.com/ybw0014/GuizhanLibPlugin")

                licenses {
                    license {
                        name.set("GPL-3.0 license")
                        url.set("https://github.com/ybw0014/GuizhanLibPlugin/blob/master/LICENSE")
                        distribution.set("repo")
                    }
                }

                developers {
                    developer {
                        name.set("ybw0014")
                        url.set("https://ybw0014.dev/")
                    }
                }

                scm {
                    connection.set("scm:git:git://github.com/ybw0014/GuizhanLibPlugin.git")
                    developerConnection.set("scm:git:ssh://github.com:ybw0014/GuizhanLibPlugin.git")
                    url.set("https://github.com/ybw0014/GuizhanLibPlugin/tree/master")
                }
            }
        }
    }
}

signing {
    // no need to sign when building
    if (!version.toString().startsWith("Build")) {
        sign(publishing.publications["maven"])
    }
}

nexusPublishing {
    repositories {
        sonatype {
            nexusUrl.set(uri("https://ossrh-staging-api.central.sonatype.com/service/local/"))
            snapshotRepositoryUrl.set(uri("https://central.sonatype.com/repository/maven-snapshots/"))
        }
    }
}

tasks.named("publish") {
    dependsOn(tasks.named("publishToSonatype"))
    dependsOn(tasks.named("closeAndReleaseSonatypeStagingRepository"))
}

configure<com.diffplug.gradle.spotless.SpotlessExtension> {
    java {
        forbidWildcardImports()
        removeUnusedImports()
        googleJavaFormat().aosp()
        formatAnnotations()
    }
}

bukkit {
    main = "$mainPackage.GuizhanLib"
    apiVersion = "1.18"
    authors = listOf("ybw0014")
    description = "A library plugin for Simplified Chinese Slimefun addons."
    website = "https://github.com/ybw0014/GuizhanLibPlugin"
    softDepend = listOf("Slimefun")
    loadBefore = listOf("Slimefun")
    commands {
        register("guizhanlibplugin") {
            aliases = listOf("guizhanlib", "gzl", "gzlib")
            permission = "guizhanlibplugin.updater"
        }
    }
    permissions {
        register("guizhanlibplugin.updater") {
            description = "Manage plugin updates."
            default = net.minecrell.pluginyml.bukkit.BukkitPluginDescription.Permission.Default.OP
        }
    }
}

tasks.runServer {
    // downloads the consumer test plugins from the Guizhan Resources site; the endpoint
    // /api/v1/projects/{slug}/versions/latest/download always serves the primary jar anonymously
    downloadPlugins {
        url("https://resources.guizhanss.com/api/v1/projects/extraheads/versions/latest/download")
        url("https://resources.guizhanss.com/api/v1/projects/slimehud/versions/latest/download")
    }
    jvmArgs("-Dcom.mojang.eula.agree=true")
    minecraftVersion("1.21.10")
}
