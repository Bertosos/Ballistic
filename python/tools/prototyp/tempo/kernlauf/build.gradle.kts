plugins { id("org.jetbrains.kotlin.jvm") version "2.0.21" }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }; sourceSets["main"].kotlin.srcDir(".") }
dependencies { implementation(files("../../../../../android/kern/build/classes/kotlin/main")) }
tasks.register("cp") { doLast { File("cp.txt").writeText(sourceSets["main"].runtimeClasspath.asPath) } }
