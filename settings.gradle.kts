rootProject.name = "orca-policy-plugin"

pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven { url = uri("https://spinnaker-releases.bintray.com/jars") }
    }
}
