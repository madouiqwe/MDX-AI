plugins {
    kotlin("jvm") version "2.0.21"
    kotlin("plugin.serialization") version "2.0.21"
    application
}

group = "com.mdx"
version = "3.1.0"

dependencies {
    implementation("io.ktor:ktor-server-core-jvm:3.0.2")
    implementation("io.ktor:ktor-server-netty-jvm:3.0.2")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:3.0.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm:3.0.2")
    implementation("io.ktor:ktor-client-core-jvm:3.0.2")
    implementation("io.ktor:ktor-client-cio-jvm:3.0.2")
    implementation("io.ktor:ktor-client-content-negotiation-jvm:3.0.2")
    implementation("ch.qos.logback:logback-classic:1.5.16")

    testImplementation(kotlin("test"))
    testImplementation("io.ktor:ktor-server-test-host-jvm:3.0.2")
    testImplementation("io.ktor:ktor-client-content-negotiation-jvm:3.0.2")
    testImplementation("io.ktor:ktor-client-mock-jvm:3.0.2")
}

application {
    mainClass.set("com.mdx.server.ApplicationKt")
}

kotlin {
    jvmToolchain(17)
}

tasks.test {
    useJUnit()
    testLogging {
        events("passed", "failed", "skipped")
    }
}
