plugins {
    id("java-library")
    id("com.gradleup.shadow") version "8.3.6"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
    implementation("org.xerial:sqlite-jdbc:3.47.1.0")
    implementation("net.dv8tion:JDA:5.3.2")
    implementation("com.github.retrooper:packetevents-spigot:2.15.1") {
        // Adventure and Netty are provided by the Paper server at runtime.
        exclude(group = "net.kyori")
    }
    // Paper does not ship adventure-nbt, which PacketEvents uses for registries.
    implementation("net.kyori:adventure-nbt:5.2.0")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks {
    runServer {
        minecraftVersion("26.3")
        jvmArgs("-Xms2G", "-Xmx2G")
    }
    processResources {
        val props = mapOf("version" to version)
        filesMatching("plugin.yml") { expand(props) }
    }
    shadowJar {
        archiveClassifier.set("")
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
        mergeServiceFiles()
    }
    build { dependsOn(shadowJar) }
}