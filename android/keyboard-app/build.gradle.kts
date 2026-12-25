import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Modelos de voz: NO van al repositorio (pesan cientos de MB). `scripts/descargar-motores.sh` los baja de sus
// fuentes oficiales a `android/models/`. Se pueden poner en otro lugar con -PtitansAsrInputs=<carpeta>. Gradle
// comprueba la huella SHA-256 de cada archivo antes de empaquetarlo.
val audioCompartido = rootProject.layout.projectDirectory.dir(
    "core/src/main/kotlin/com/titanskeyboard/core/audio",
)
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

// 1.6.0 · Voces Titans (NeuTTS): no van en el repositorio ni con su licencia (ver THIRD_PARTY_LICENSES.md). Salen de una
// carpeta aparte (`-PtitansVocesInputs=…`), con sus huellas fijadas. Sin ella, la APK lee con la voz del teléfono.
val voces = providers.gradleProperty("titansVocesInputs").map { file(it) }
    .orElse(layout.buildDirectory.dir("voces-inputs").map { it.asFile }).get()
val hayVoces = voces.resolve("assets/neutts/voces.json").isFile
if (!hayVoces) logger.warn("Voces Titans: no está $voces; la APK sale sin ellas.")
// 1.6.0: sin `neutts-data/zh_g2p.bin` (14 MB). NeuTTS 2.0.0 solo lo abre con el idioma «zh» y aquí siempre se pide «es».
val hashesVoces = mapOf(
    "assets/neutts/AVISOS.md" to "5f637d49118c29023051691e8f3d1371b03b1ae600cda0f1241d945cb1d09b99",
    "assets/neutts/LICENSE.txt" to "c3308963748766e2617138a754a0f6915564aae7a4cc31c7d60dc30abf326224",
    "assets/neutts/aria.mtv" to "0331a22be96029eb894d339b165dd5ddc87b2fd4d376b22ada1fa88197fdc92b",
    "assets/neutts/atlas.mtv" to "e33d3149d7737d9e7f0e2a44c0da150d559d255502b3ada965db3c1ef02ccb03",
    "assets/neutts/destinny.mtv" to "2e24f317132ed51b53c806ea8ef1d382b642540e81e4bb80f37452d00f2ba089",
    "assets/neutts/modelo/neutts-backbone-q8_0.gguf" to "03385d49ed39ff33cb560cb996b4d687c2bd504d9f9cc4bc1e829ee6deb7c119",
    "assets/neutts/modelo/neutts-decoder-q8_0.gguf" to "3d08dd4dc9ba827b15aa14dc6e3f84bf5fee78d72f4e70ceb204090025bdc72d",
    "assets/neutts/neutts-data/base/acronyms.txt" to "9e653d0477290c36e0570901d3f6dbf35f369e06aa551dc23770bb700e154555",
    "assets/neutts/neutts-data/english/acronyms.txt" to "8e4a9a8337bda4ae2a708e32fba44eb5ac858e1200830604634dedad0e613251",
    "assets/neutts/neutts-data/french/acronyms.txt" to "2da5437f5870ee8d32b98f4af14c9a76a5f4decee87497c16611d4a43a7ba33c",
    "assets/neutts/neutts-data/german/acronyms.txt" to "9d1e2f5bc7c544f5348f96241828e64300cd8ca53f122023d736a7879e025678",
    "assets/neutts/neutts-data/korean/acronyms.txt" to "6b31155fc7cf4154190f8391f64dd917f2729164979dfb228982a09b4203ec71",
    "assets/neutts/neutts-data/portuguese/acronyms.txt" to "e3c7292c00a8ddc6f11789fceac7a6383c5810e729da96206b1cd1db9a47ba1a",
    "assets/neutts/neutts-data/spanish/acronyms.txt" to "794cea3e618ce1e161112667bd16ba4a1deffaff3eb6f555b2bb46139caf45bc",
    "assets/neutts/prometeo.mtv" to "f3bb72907acf39c58ae1d8e8b6f675cc13d0e8b17e1c99862d4cb1f020ec2e8b",
    "assets/neutts/voces.json" to "4f1695073eb3b55e0261cfe02873c1e1fa75dfbb53e7f57f49756526ec476416",
    "jniLibs/arm64-v8a/libneutts.so" to "07b3a745608a64791d80f99b32e002638c39779e5e2f65086ac3b40ca75c6a10",
    "jniLibs/arm64-v8a/libtitansneutts.so" to "5a72adf45a9bae3d81b362e644d6aa525feb823569ce699dfaf0d98971eafa2c",
)
val verificarVoces by tasks.registering {
    inputs.files(hashesVoces.keys.map(voces::resolve))
    doLast {
        // libneutts_telemetry.so (los informes de uso) nunca va.
        val nativas = voces.resolve("jniLibs").walkTopDown().filter { it.isFile }.map { it.name }.toSet()
        check(nativas == setOf("libneutts.so", "libtitansneutts.so")) { "Inventario de bibliotecas de voz inesperado" }
        for ((ruta, esperado) in hashesVoces) {
            val archivo = voces.resolve(ruta)
            check(archivo.isFile) { "Falta el insumo de voz: $ruta" }
            val digest = MessageDigest.getInstance("SHA-256")
            archivo.inputStream().use { entrada ->
                val bloque = ByteArray(64 * 1024)
                while (true) { val n = entrada.read(bloque); if (n < 0) break; digest.update(bloque, 0, n) }
            }
            check(digest.digest().joinToString("") { "%02x".format(it) } == esperado) { "SHA-256 incorrecto para $ruta" }
        }
    }
}
val assetsVoces = layout.buildDirectory.dir("generated/voces-titans")
val prepararVoces by tasks.registering(Sync::class) {
    dependsOn(verificarVoces)
    inputs.property("huellas", hashesVoces)
    from(voces.resolve("assets")) { include(hashesVoces.keys.filter { it.startsWith("assets/") }.map { it.removePrefix("assets/") }) }
    from(layout.projectDirectory.dir("licencias-neutts")) { into("neutts/licenses") }
    into(assetsVoces)
    // Cambia solo si cambian las voces: así el teléfono no vuelve a copiarlas en cada actualización de la app.
    doLast {
        val junto = hashesVoces.toSortedMap().entries.joinToString("\n") { it.key + " " + it.value }
        val sello = MessageDigest.getInstance("SHA-256").digest(junto.toByteArray()).joinToString("") { "%02x".format(it) }
        assetsVoces.get().file("neutts/sello.txt").asFile.writeText(sello)
    }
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
        versionCode = 10
        versionName = "1.6.0-beta"
        ndk { abiFilters += "arm64-v8a" }
        proguardFiles("reglas-voces.pro")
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
        assets.srcDir(assetsMotoresLocales)
        jniLibs.srcDir(asr.resolve("jni"))
        if (hayVoces) {
            assets.srcDir(assetsVoces)
            jniLibs.srcDir(voces.resolve("jniLibs"))
        }
    }
    androidResources { noCompress += listOf("onnx", "bin", "gguf", "mtv") }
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

tasks.named("preBuild") { dependsOn(prepararMotoresLocales) }
if (hayVoces) tasks.named("preBuild") { dependsOn(prepararVoces) }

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

// 1.4.0: prueba optativa con el paquete de Parakeet ya descargado, sin red (comprueba las huellas fijadas de punta a punta).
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
