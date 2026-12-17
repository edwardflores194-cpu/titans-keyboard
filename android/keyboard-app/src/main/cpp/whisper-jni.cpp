#include <android/asset_manager_jni.h>
#include <jni.h>
#include <atomic>
#include <algorithm>
#include <limits>
#include <memory>
#include <string>
#include <vector>
#include "whisper.h"

namespace {
struct Modelo {
    whisper_context *contexto;
    std::atomic_bool cancelado{false};
    ~Modelo() { whisper_free(contexto); }
};

struct AudioTemporal {
    explicit AudioTemporal(size_t cantidad) : datos(cantidad) {}
    ~AudioTemporal() {
        volatile float *limpiar = datos.data();
        for (size_t i = 0; i < datos.size(); ++i) limpiar[i] = 0;
    }
    std::vector<float> datos;
};

size_t leer(void *origen, void *destino, size_t cantidad) {
    auto *asset = static_cast<AAsset *>(origen);
    auto *buffer = static_cast<char *>(destino);
    size_t leido = 0;
    while (leido < cantidad) {
        const auto bloque = std::min(cantidad - leido, size_t(std::numeric_limits<int>::max()));
        const int n = AAsset_read(asset, buffer + leido, bloque);
        if (n <= 0) break;
        leido += n;
    }
    return leido;
}

void sinLog(ggml_log_level, const char *, void *) {}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_titanskeyboard_app_WhisperNativo_abrir(
    JNIEnv *env, jobject, jobject assets) try {
    auto *manager = AAssetManager_fromJava(env, assets);
    if (!manager) return 0;
    std::unique_ptr<AAsset, decltype(&AAsset_close)> archivo(
        AAssetManager_open(manager, "asr/ggml-base-q5_1.bin", AASSET_MODE_STREAMING),
        &AAsset_close);
    if (!archivo) return 0;
    whisper_log_set(sinLog, nullptr);
    whisper_model_loader loader{};
    loader.context = archivo.get();
    loader.read = leer;
    loader.eof = [](void *p) { return AAsset_getRemainingLength64(static_cast<AAsset *>(p)) == 0; };
    loader.close = [](void *) {};
    auto params = whisper_context_default_params();
    params.use_gpu = false;
    std::unique_ptr<whisper_context, decltype(&whisper_free)> contexto(
        whisper_init_with_params(&loader, params), &whisper_free);
    if (!contexto) return 0;
    auto *modelo = new Modelo{contexto.get()};
    contexto.release();
    return reinterpret_cast<jlong>(modelo);
} catch (...) {
    return 0;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_titanskeyboard_app_WhisperNativo_transcribir(
    JNIEnv *env, jobject, jlong handle, jfloatArray pcm, jboolean ingles) try {
    auto *modelo = reinterpret_cast<Modelo *>(handle);
    const auto cantidad = env->GetArrayLength(pcm);
    if (cantidad <= 0 || cantidad > 16 * 16000 || modelo->cancelado.load()) return nullptr;
    AudioTemporal audio(cantidad);
    env->GetFloatArrayRegion(pcm, 0, cantidad, audio.datos.data());
    if (env->ExceptionCheck()) return nullptr;
    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = 4;
    params.language = ingles ? "en" : "es";
    params.translate = false;
    params.no_context = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.suppress_nst = true;
    params.abort_callback = [](void *p) { return static_cast<Modelo *>(p)->cancelado.load(); };
    params.abort_callback_user_data = modelo;
    const auto resultado = whisper_full(modelo->contexto, params, audio.datos.data(), cantidad);
    if (resultado != 0 || modelo->cancelado.load()) return nullptr;

    std::string texto;
    for (int i = 0; i < whisper_full_n_segments(modelo->contexto); ++i) {
        texto += whisper_full_get_segment_text(modelo->contexto, i);
    }
    auto bytes = env->NewByteArray(static_cast<jsize>(texto.size()));
    if (bytes && !texto.empty()) {
        env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(texto.size()),
                                reinterpret_cast<const jbyte *>(texto.data()));
    }
    return bytes;
} catch (...) {
    return nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_com_titanskeyboard_app_WhisperNativo_cancelar(JNIEnv *, jobject, jlong handle) {
    reinterpret_cast<Modelo *>(handle)->cancelado.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_com_titanskeyboard_app_WhisperNativo_liberar(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Modelo *>(handle);
}
