plugins { alias(libs.plugins.kotlin.jvm) }

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
dependencies { testImplementation(libs.junit) }
tasks.test { useJUnit() }
tasks.processTestResources { from(rootProject.layout.projectDirectory.dir("fixtures")) }
