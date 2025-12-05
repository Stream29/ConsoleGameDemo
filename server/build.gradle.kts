plugins {
    id("buildsrc.convention.kotlin-jvm")
    alias(libs.plugins.kotlinPluginSerialization)
    alias(libs.plugins.shadow)
    application
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.ktorServerCore)
    implementation(libs.ktorServerNetty)
    implementation(libs.ktorServerContentNegotiation)
    implementation(libs.ktorServerWebsockets)
    implementation(libs.ktorSerializationKotlinxJson)
    implementation(libs.koogAgents)
    implementation(libs.koogPromptLlms)
    implementation(libs.logbackClassic)
    testImplementation(kotlin("test"))
}

application {
    mainClass = "io.github.stream29.server.ServerMainKt"
}

tasks.shadowJar {
    archiveClassifier.set("all")
    mergeServiceFiles()
}
