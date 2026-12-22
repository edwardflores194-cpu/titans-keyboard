import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Modelos de voz: NO van al repositorio (pesan cientos de MB). `scripts/descargar-motores.sh` los baja de sus
// fuentes oficiales a `android/models/`. Se pueden poner en otro lugar con -PtitansVoskModel=<carpeta> y
// -PtitansAsrInputs=<carpeta>. Gradle comprueba la huella SHA-256 de cada archivo antes de empaquetarlo.
val modeloVosk = providers.gradleProperty("titansVoskModel")
    .map { rootProject.layout.projectDirectory.dir(it) }
    .orElse(rootProject.layout.projectDirectory.dir("models/vosk-es")).get()
val assetsDictado = layout.buildDirectory.dir("generated/keyboard-dictation-assets")
val audioCompartido = rootProject.layout.projectDirectory.dir(
    "core/src/main/kotlin/com/titanskeyboard/core/audio",
)
val verificarModeloVosk by tasks.registering {
    inputs.dir(modeloVosk)
    doLast {
        val archivos = listOf(
            "am/final.mdl", "conf/mfcc.conf", "conf/model.conf", "graph/Gr.fst",
            "graph/HCLr.fst", "graph/disambig_tid.int", "graph/phones/word_boundary.int",
            "ivector/final.dubm", "ivector/final.ie", "ivector/final.mat",
            "ivector/global_cmvn.stats", "ivector/online_cmvn.conf", "ivector/splice.conf",
        )
        archivos.forEach { ruta ->
            val archivo = modeloVosk.file(ruta).asFile
            check(archivo.isFile && archivo.length() > 0) { "Falta el recurso del modelo Vosk español: $ruta" }
        }
    }
}
val prepararModeloVosk by tasks.registering(Sync::class) {
    dependsOn(verificarModeloVosk)
    from(modeloVosk) { into("vosk-es") }
    into(assetsDictado)
}

val insumosAsr = providers.gradleProperty("titansAsrInputs")
    .map { file(it) }
    .orElse(provider { rootProject.file("models/asr-inputs") })
val asr = insumosAsr.get()
val sherpaAar = asr.resolve("sherpa-onnx-2.0.4.aar")
val hashesAsr = mapOf(
    "sherpa-onnx-2.0.4.aar" to "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc",
    "asr/ggml-base-q5_1.bin" to "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
    "asr/silero_vad.onnx" to "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
    "asr/canary/encoder.int8.onnx" to "7a75b4e2a5857a6dcc0819503bbe3fad66943db4a3ccf21d3f27c633667d303f",
    "asr/canary/decoder.int8.onnx" to "e41a2ab9c0c2fe81a1e8ade5a45fb02a74bc4db7d1f91b89a54a25e2cf79cba2",
    "asr/canary/tokens.txt" to "2dae6fc7815f9640645e0c765522b278ee0cef49b482d91f6913e334628d3e77",
)
val verificarMotoresLocales by tasks.registering {
    inputs.files(hashesAsr.keys.map(asr::resolve))
    val nativa = asr.resolve("jni/arm64-v8a/libtitans_whisper.so")
    val huellaNativa = asr.resolve("whisper-jni.sha256")
    inputs.files(nativa, huellaNativa)
    doLast {
        val nativas = asr.resolve("jni").walkTopDown().filter { it.isFile }
            .map { it.relativeTo(asr).invariantSeparatorsPath }.toList()
        check(nativas == listOf("jni/arm64-v8a/libtitans_whisper.so")) {
            "Inventario de bibliotecas ASR local inesperado"
        }
        val huella = huellaNativa.readText().trim().lowercase()
        check(huella.matches(Regex("[0-9a-f]{64}"))) { "Huella de Whisper JNI inválida" }
        val verificados = hashesAsr + ("jni/arm64-v8a/libtitans_whisper.so" to huella)
        for ((ruta, esperado) in verificados) {
            val archivo = asr.resolve(ruta)
            check(archivo.isFile) { "Falta el insumo local de ASR: $ruta" }
            val digest = MessageDigest.getInstance("SHA-256")
            archivo.inputStream().buffered().use { entrada ->
                val buffer = ByteArray(64 * 1024)
                var cantidad = entrada.read(buffer)
                while (cantidad != -1) {
                    digest.update(buffer, 0, cantidad)
                    cantidad = entrada.read(buffer)
                }
            }
            val real = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            check(real == esperado) { "SHA-256 incorrecto para $ruta" }
        }
    }
}
val assetsMotoresLocales = layout.buildDirectory.dir("generated/local-asr")
val prepararMotoresLocales by tasks.registering(Sync::class) {
    dependsOn(verificarMotoresLocales)
    from(asr.resolve("asr")) {
        include(hashesAsr.keys.filter { it.startsWith("asr/") }.map { it.removePrefix("asr/") })
        into("asr")
    }
    into(assetsMotoresLocales)
}

android {
    namespace = "com.titanskeyboard.app"
    compileSdk = 35
    defaultConfig {
        // Paquete propio de la app: se puede instalar al lado de otras compilaciones con otro paquete
        // (el `namespace` y los paquetes Kotlin no cambian; las «authorities» usan ${applicationId}).
        applicationId = "com.titanskeyboard.app"
        minSdk = 31
        targetSdk = 35
        versionCode = 8
        versionName = "1.4.0-beta"
        ndk { abiFilters += "arm64-v8a" }
    }
    // Firma de lanzamiento: SOLO desde variables de entorno (la llave nunca va al repositorio).
    // Sin las cuatro variables, `assembleRelease` falla con un mensaje claro; nunca usa una llave de depuración.
    val firma = listOf("TITANS_KEYSTORE", "TITANS_KEYSTORE_PASS", "TITANS_KEY_ALIAS", "TITANS_KEY_PASS")
        .associateWith { System.getenv(it)?.takeIf(String::isNotBlank) }
    signingConfigs {
        if (firma.values.all { it != null }) {
            create("lanzamiento") {
                storeFile = file(firma.getValue("TITANS_KEYSTORE")!!)
                storePassword = firma.getValue("TITANS_KEYSTORE_PASS")
                keyAlias = firma.getValue("TITANS_KEY_ALIAS")
                keyPassword = firma.getValue("TITANS_KEY_PASS")
            }
        }
    }
    buildTypes {
        // Compilación de desarrollo: firmada con la llave de depuración local de cada quien.
        named("debug") { isDebuggable = false }
        named("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("lanzamiento")
        }
    }
    sourceSets.named("main") {
        assets.srcDir(assetsDictado)
        assets.srcDir(assetsMotoresLocales)
        jniLibs.srcDir(asr.resolve("jni"))
    }
    androidResources { noCompress += listOf("onnx", "bin") }
    // La API Kotlin carga la JNI y ONNX Runtime, no las API públicas C/C++.
    packaging.jniLibs.excludes += setOf(
        "**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so",
    )
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

kotlin.sourceSets.named("main") {
    // Compila el coordinador sin incorporar el resto de :core a la APK autónoma.
    kotlin.srcDir(audioCompartido)
}

tasks.named("preBuild") { dependsOn(prepararModeloVosk, prepararMotoresLocales) }

val comprobarFirmaLanzamiento by tasks.registering {
    val faltan = listOf("TITANS_KEYSTORE", "TITANS_KEYSTORE_PASS", "TITANS_KEY_ALIAS", "TITANS_KEY_PASS")
        .filter { System.getenv(it).isNullOrBlank() }
    doLast {
        check(faltan.isEmpty()) {
            "Release signing needs these environment variables: ${faltan.joinToString()}. " +
                "Faltan estas variables de entorno para firmar la versión de lanzamiento. " +
                "For development builds use assembleDebug."
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(comprobarFirmaLanzamiento) }

// Prueba optativa con el paquete ya descargado, sin red ni distribución de los pesos.
providers.gradleProperty("titansPruebaNemotron").orNull?.let { paquete ->
    tasks.withType<Test>().configureEach {
        inputs.file(paquete)
        systemProperty("titansPruebaNemotron", paquete)
    }
}
// 1.4.0: lo mismo con el paquete de Parakeet ya descargado (comprueba las huellas fijadas de punta a punta).
providers.gradleProperty("titansPruebaParakeet").orNull?.let { paquete ->
    tasks.withType<Test>().configureEach {
        inputs.file(paquete)
        systemProperty("titansPruebaParakeet", paquete)
    }
}

dependencies {
    implementation(project(":keyboard"))
    implementation("org.apache.commons:commons-compress:1.28.0")
    // 1.4.0 · «IA del teléfono»: Gemini Nano por ML Kit GenAI Prompt API (AICore). Versión estable del Maven de Google.
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    // 1.4.0 · «Modelo propio del teléfono»: MediaPipe LLM Inference (Apache-2.0, Maven de Google). Corre un modelo `.task`
    // descargado aparte (Qwen2.5-1.5B-Instruct); el modelo nunca va dentro de la APK.
    implementation("com.google.mediapipe:tasks-genai:0.10.35")
    implementation(files(sherpaAar).builtBy(verificarMotoresLocales))
    testImplementation("junit:junit:4.13.2")
}
