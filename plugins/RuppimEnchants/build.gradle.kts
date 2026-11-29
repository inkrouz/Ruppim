plugins {
    java
}

group = "su.ruppim"
version = "1.0.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

evaluationDependsOn(":")

val core = project(":")

dependencies {
    // the plugin is compiled against the Ruppim classes, the server provides them at run time
    compileOnly(core.sourceSets["main"].output)
    compileOnly(files(core.sourceSets["main"].compileClasspath))
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        dependsOn(":classes")
    }
    jar {
        archiveBaseName.set("RuppimEnchants")
        archiveVersion.set("")
    }
}
