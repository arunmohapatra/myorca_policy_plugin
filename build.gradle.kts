plugins {
    kotlin("jvm") version "1.6.21"
    kotlin("plugin.spring") version "1.6.21"
    id("io.spinnaker.plugin.bundler") version "8.32.1"
    id("org.springframework.boot") version "2.7.5" apply false
    id("io.spring.dependency-management") version "1.0.15.RELEASE"
}

group = "com.yourcompany.spinnaker.plugins"
version = "1.0.0"

repositories {
    mavenCentral()
    maven { url = uri("https://spinnaker-releases.bintray.com/jars") }
}

dependencies {
    // Spinnaker dependencies
    compileOnly("io.spinnaker.orca:orca-api:8.36.0")
    compileOnly("io.spinnaker.orca:orca-core:8.36.0")
    compileOnly("io.spinnaker.kork:kork-plugins-api:7.254.0")
    compileOnly("io.spinnaker.kork:kork-annotations:7.254.0")

    // Plugin framework
    compileOnly("org.pf4j:pf4j:3.6.0")

    // Spring
    compileOnly("org.springframework:spring-context:5.3.23")
    compileOnly("org.springframework.boot:spring-boot-autoconfigure:2.7.5")

    // Kotlin
    implementation("org.jetbrains.kotlin:kotlin-stdlib")
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    // HTTP Client
    implementation("com.squareup.okhttp3:okhttp:4.11.0")

    // JSON
    implementation("com.fasterxml.jackson.core:jackson-databind:2.14.0")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.14.0")

    // Logging
    compileOnly("org.slf4j:slf4j-api:1.7.36")

    // Test dependencies
    testImplementation("io.spinnaker.orca:orca-api:8.36.0")
    testImplementation("io.spinnaker.orca:orca-core:8.36.0")
    testImplementation("org.junit.jupiter:junit-jupiter:5.9.0")
    testImplementation("org.mockito.kotlin:mockito-kotlin:4.1.0")
    testImplementation("org.mockito:mockito-core:4.8.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.11.0")
    testImplementation("org.assertj:assertj-core:3.23.1")
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
    kotlinOptions {
        freeCompilerArgs = listOf("-Xjsr305=strict")
        jvmTarget = "11"
    }
}

tasks.test {
    useJUnitPlatform()
}

spinnakerBundle {
    pluginId = "MyOrca.PolicyEngine"
    description = "Policy enforcement plugin for Orca using Open Policy Agent"
    provider = "YourCompany"
    version = project.version.toString()
}
