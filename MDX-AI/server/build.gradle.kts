plugins {
    kotlin("jvm") version "2.0.21"
    kotlin("plugin.serialization") version "2.0.21"
    application
}
dependencies {
    implementation("io.ktor:ktor-server-core-jvm:3.0.2")
    implementation("io.ktor:ktor-server-netty-jvm:3.0.2")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:3.0.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm:3.0.2")
    implementation("io.ktor:ktor-server-cors-jvm:3.0.2")
    implementation("io.ktor:ktor-client-core-jvm:3.0.2")
    implementation("io.ktor:ktor-client-cio-jvm:3.0.2")
    implementation("io.ktor:ktor-client-content-negotiation-jvm:3.0.2")
    testImplementation(kotlin("test"))
}
application { mainClass.set("com.mdx.server.ApplicationKt") }
kotlin { jvmToolchain(17) }
