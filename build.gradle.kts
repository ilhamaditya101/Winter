plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
}

group = "com.winterplugin"
version = "1.0.0"

java {
    // Paper 1.20.1 berjalan di Java 17
    toolchain.languageVersion = JavaLanguageVersion.of(17)
}

dependencies {
    paperweight.paperDevBundle("1.20.1-R0.1-SNAPSHOT")
}

// Server 1.20.1 masih memakai Spigot mapping, jadi jar harus di-reobf
paperweight.reobfArtifactConfiguration =
    io.papermc.paperweight.userdev.ReobfArtifactConfiguration.REOBF_PRODUCTION

tasks {
    compileJava { options.encoding = "UTF-8" }
    assemble { dependsOn(reobfJar) }
}
