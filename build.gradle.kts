plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.8"
}
repositories { mavenCentral(); maven("https://repo.papermc.io/repository/maven-public/") }
dependencies { paperweight.paperDevBundle("1.21.4-R0.1-SNAPSHOT") }
java { toolchain.languageVersion.set(JavaLanguageVersion.of(21)) }
paperweight.reobfArtifactConfiguration = io.papermc.paperweight.userdev.ReobfArtifactConfiguration.MOJANG_PRODUCTION
