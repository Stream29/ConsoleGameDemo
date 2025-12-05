plugins {
    id("buildsrc.convention.kotlin-jvm")
    alias(libs.plugins.kotlinPluginSerialization)
    alias(libs.plugins.kotlinPluginCompose)
    alias(libs.plugins.shadow)
    application
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.kotlinxSerialization)
    implementation(libs.ktorClientCore)
    implementation(libs.ktorClientCio)
    implementation(libs.ktorClientContentNegotiation)
    implementation(libs.ktorClientWebsockets)
    implementation(libs.ktorSerializationKotlinxJson)
    implementation(libs.kotlinxCoroutines)
    implementation(libs.mosaicRuntime)
    implementation(libs.logbackClassic)
    testImplementation(kotlin("test"))
}

application {
    mainClass = "io.github.stream29.client.ClientMainKt"
}

tasks.shadowJar {
    archiveClassifier.set("all")
    mergeServiceFiles()
}
