import java.util.Properties

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.sonarqube)
}

sonar {
    properties {
        val localProperties = Properties()
        val localPropertiesFile = rootProject.file("local2.properties")
        if (localPropertiesFile.exists()) {
            localProperties.load(localPropertiesFile.inputStream())
        }
        val token = localProperties.getProperty("SONAR_TOKEN")?: System.getenv("SONAR_TOKEN")
        property("sonar.projectKey", "svTimerDroid")
        property("sonar.projectName", "svTimerDroid")
        property("sonar.host.url", "http://localhost:9000")
        property("sonar.token", token)
        property("sonar.java.binaries", "app/build/intermediates/javac/debug/classes, app/build/tmp/kotlin-classes/debug")
        property("sonar.language", "kotlin")
    }
}